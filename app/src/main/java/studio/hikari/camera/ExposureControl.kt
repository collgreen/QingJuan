package studio.hikari.camera

import androidx.camera.core.Camera
import androidx.compose.runtime.*
import android.os.Handler
import android.os.Looper
import java.util.Locale
import java.util.concurrent.Executor

/** Indices belong to this CameraX camera, not to a preset EV scale. */
internal data class EvRange(val min: Int, val max: Int, val step: Float) {
    fun ev(index: Int) = index.coerceIn(min,max)*step
    fun label(index: Int): String {
        if (index==0) return "0 EV"
        val value=String.format(Locale.ROOT,"%+.2f",ev(index)).trimEnd('0').trimEnd('.')
        return "$value EV"
    }
    companion object {
        fun supported(min:Int,max:Int,step:Float): EvRange? =
            if (min<=0 && max>=0 && min<max && step.isFinite() && step>0f) EvRange(min,max,step) else null
    }
}

/** Main-thread only. A newer slider position supersedes any earlier CameraX future. */
internal class ExposureControl(private val main:Executor, private val notifyFailure:()->Unit) {
    var range by mutableStateOf<EvRange?>(null)
        private set
    var index by mutableIntStateOf(0)
        private set
    var applying by mutableStateOf(false)
        private set
    private var applied=0
    private var camera:Camera?=null
    private val handler=Handler(Looper.getMainLooper())
    private var revision=0L
    private var deadline:Runnable?=null

    fun bind(cam:Camera) {
        val state=cam.cameraInfo.exposureState
        if (!state.isExposureCompensationSupported) return
        val bounds=state.exposureCompensationRange
        val limits=EvRange.supported(bounds.lower,bounds.upper,state.exposureCompensationStep.toFloat()) ?: return
        camera=cam
        range=limits
        applied=state.exposureCompensationIndex.coerceIn(limits.min,limits.max)
        index=applied
    }

    fun set(value:Int) {
        val limits=range ?: return
        val target=value.coerceIn(limits.min,limits.max)
        if (target!=index) submit(target)
    }

    fun resume() {
        val cam=camera ?: return
        // CameraX may reset controls when a lifecycle-bound camera reopens.
        if (!applying && cam.cameraInfo.exposureState.exposureCompensationIndex!=index) submit(index)
    }

    fun pause() {
        cancel()
        index=applied
    }

    private fun cancel() {
        revision++
        deadline?.let { handler.removeCallbacks(it) }
        deadline=null
        applying=false
    }

    fun release() {
        cancel()
        camera=null
    }

    private fun submit(target:Int, restoring:Boolean=false) {
        val cam=camera ?: return
        cancel()
        val request=revision
        index=target
        applying=true
        fun settle(accepted:Boolean) {
            if (request!=revision) return
            cancel()
            if (accepted) {
                applied=target
            } else if (!restoring) {
                notifyFailure()
                submit(applied,restoring=true)
            } else {
                // Do not block the shutter indefinitely if the camera rejects EV.
                index=applied
                range=null
                camera=null
            }
        }
        val result=try { cam.cameraControl.setExposureCompensationIndex(target) }
        catch (_:RuntimeException) { settle(false); return }
        deadline=Runnable { settle(false) }.also { handler.postDelayed(it,2200) }
        result.addListener({
            if (request==revision) settle(runCatching { result.get()==target }.getOrDefault(false))
        },main)
    }
}
