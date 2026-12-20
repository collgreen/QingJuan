package studio.hikari.camera

import android.util.Log
import android.util.Rational
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.*
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.runtime.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal class Lens(private val activity:ComponentActivity, val front:Boolean, initialRotation:Int,
                    private val photos:PhotoStore, private val initialZoom:Float,
                    private val onZoomApplied:(Float)->Unit) {
    private val analyzer = Executors.newSingleThreadExecutor()
    private val main = activity.mainExecutor
    private var provider:ProcessCameraProvider?=null
    private var camera:Camera?=null
    private var closed=false
    var rotation by mutableIntStateOf(initialRotation)
        private set
    val exposure=ExposureControl(main) {
        android.widget.Toast.makeText(activity,"曝光补偿未生效，正在恢复",android.widget.Toast.LENGTH_SHORT).show()
    }
    private val selector=if(front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
    private fun resolution(width:Int,height:Int) = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(ResolutionStrategy(Size(width,height),ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()
    private val profile=LensProfile(android.os.Build.MODEL,front)
    private val optics=PreviewOptics(profile)
    private var zoomSequence=0L
    private var confirmedZoom=1f
    private var pendingZoom:Runnable?=null
    var changing by mutableStateOf(false)
        private set
    var optic by mutableStateOf<String?>(null)
        private set
    private val report=CaptureReport { frame ->
        main.execute {
            if (!closed && !changing && view.streaming && ready) {
                val previous=optics.reading?.physical
                optics.accept(frame,zoom)
                if(previous!=null && previous!=optics.reading?.physical) view.resetFaces()
                optic=optics.label
            }
        }
    }
    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private val still=ImageCapture.Builder().setTargetRotation(rotation)
        .setResolutionSelector(resolution(4096,3072)).setJpegQuality(98)
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
        .apply { Camera2Interop.Extender(this).setSessionCaptureCallback(report) }.build()
    private val analysis=ImageAnalysis.Builder().setTargetRotation(rotation)
        .setResolutionSelector(resolution(960,720))
        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
        .setOutputImageRotationEnabled(true)
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
    var failed by mutableStateOf(false)
    var ready by mutableStateOf(false)
    var shooting by mutableStateOf(false)
    var canFlash by mutableStateOf(false)
    var zoom by mutableFloatStateOf(1f)
    var stops by mutableStateOf(listOf(1f))
    var flash by mutableStateOf(false)
    private val first = AtomicBoolean(true)
    val view = Viewfinder(activity,front) { failed=true }

    fun bind() {
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            if(closed) return@addListener
            try {
                val p = future.get()
                provider=p
                analysis.setAnalyzer(analyzer) { image ->
                    try {
                        view.offer(image)
                        if (first.getAndSet(false)) main.execute {
                            if(!closed) {
                                if(initialZoom!=1f) zoomTo(initialZoom)
                                ready=true
                            }
                        }
                    } catch(e:Exception) {
                        Log.e("Lens","Frame rejected",e)
                        main.execute { if(!closed) failed=true }
                    } finally { image.close() }
                }
                val portrait = activity.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT
                val viewport=ViewPort.Builder(if(portrait) Rational(3,4) else Rational(4,3),rotation).build()
                val group=UseCaseGroup.Builder().addUseCase(still).addUseCase(analysis).setViewPort(viewport).build()
                camera=p.bindToLifecycle(activity,selector,group)
                val info=checkNotNull(camera).cameraInfo
                canFlash=info.hasFlashUnit()
                exposure.bind(checkNotNull(camera))
                info.zoomState.value?.let { bounds ->
                    stops=zoomStops(front,bounds.minZoomRatio,bounds.maxZoomRatio)
                }
            } catch(e:Exception) {
                Log.e("Lens","Camera unavailable",e)
                failed=true
            }
        },main)
    }
    // The crop stays 4:3 in sensor space. Update the bound use cases together
    // rather than tearing down the camera session at every quarter turn.
    fun rotateTo(target:Int) {
        if (closed || shooting || target==rotation) return
        view.resetFaces()
        analysis.targetRotation=target
        still.targetRotation=target
        rotation=target
    }
    fun close() {
        closed=true
        exposure.release()
        cancelPendingZoom()
        analysis.clearAnalyzer()
        provider?.unbind(still,analysis)
        analyzer.execute { view.release() }
        analyzer.shutdown()
    }
    private fun cancelPendingZoom() {
        zoomSequence++
        pendingZoom?.let { view.removeCallbacks(it) }
        pendingZoom=null
        changing=false
    }
    fun suspendPreview() {
        exposure.pause()
        cancelPendingZoom()
        optics.reset()
        optic=null
    }
    fun resumePreview() {
        if (closed || camera==null) return
        exposure.resume()
        val target=zoom
        val actual=camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1f
        zoom=actual
        confirmedZoom=actual
        if (target!=actual) zoomTo(target)
    }
    fun zoomTo(value:Float) {
        if (closed || shooting || !value.isFinite()) return
        val cam=camera ?: return
        val range=cam.cameraInfo.zoomState.value ?: return
        val target=value.coerceIn(range.minZoomRatio,minOf(6f,range.maxZoomRatio))
        if(target==zoom) return
        if(kotlin.math.abs(target-zoom)>.25f) view.resetFaces()
        cancelPendingZoom()
        val sequence=zoomSequence
        optics.reset()
        optic=null
        zoom=target
        changing=true
        val future=cam.cameraControl.setZoomRatio(target)
        fun settle(success:Boolean) {
            if(closed || sequence!=zoomSequence) return
            cancelPendingZoom()
            if(success) {
                confirmedZoom=target
                onZoomApplied(target)
            } else {
                zoom=confirmedZoom
                cam.cameraControl.setZoomRatio(confirmedZoom)
                android.widget.Toast.makeText(activity,"未能切换倍率，已回到上次倍率",android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        pendingZoom=Runnable { settle(false) }.also { view.postDelayed(it,1800) }
        future.addListener({
            if(sequence==zoomSequence) settle(runCatching { future.get() }.isSuccess)
        },main)
    }
    fun focus(x:Float,y:Float) {
        val cam=camera ?: return
        val factory=DisplayOrientedMeteringPointFactory(view.display,cam.cameraInfo,1f,1f)
        val point=factory.createPoint(x,y)
        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).setAutoCancelDuration(3,TimeUnit.SECONDS).build())
    }
    fun take(retouch:Boolean,look:FilmLook) {
        if(!ready || changing || exposure.applying || shooting || closed || failed || photos.processing.value>=2 || view.visibleLook.value!=look) return
        val file = try { photos.newShot(front,retouch,look.stock,look.grainEnabled) } catch(e:Exception) { photos.error.value="存储空间不足"; return }
        shooting=true
        report.begin(front,retouch,camera?.cameraInfo?.zoomState?.value,optics.reading,look.stock,look.grainEnabled,
            rotation,exposure.range,exposure.index)
        still.flashMode = if(flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        val metadata=ImageCapture.Metadata().apply { isReversedHorizontal=false }
        val request=ImageCapture.OutputFileOptions.Builder(file).setMetadata(metadata).build()
        still.takePicture(request,main,object:ImageCapture.OnImageSavedCallback {
            override fun onCaptureStarted() { report.onStarted() }
            override fun onImageSaved(output:ImageCapture.OutputFileResults) {
                val result=report.finish()
                photos.finish(file,shotCaption(result,profile))
                shooting=false
            }
            override fun onError(exception:ImageCaptureException) {
                shooting=false
                report.finish()
                Log.e("Lens","Capture error",exception)
                file.delete()
                photos.error.value="拍摄失败，请再拍一次"
            }
        })
    }
}
