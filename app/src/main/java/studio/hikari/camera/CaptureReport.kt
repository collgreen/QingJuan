package studio.hikari.camera

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.Build
import android.os.SystemClock
import androidx.camera.core.ZoomState
import org.json.JSONObject

/** Keep preview and still results separate. Only the lens caption is persisted locally. */
internal class CaptureReport(private val onPreview:(LensReading)->Unit = {}) : CameraCaptureSession.CaptureCallback() {
    private var startedAt = 0L
    private var capture: JSONObject? = null
    private var previous:LensReading?=null
    private var lastPreviewAt=0L

    @Synchronized fun begin(front:Boolean, retouch:Boolean, zoom:ZoomState?, preview:LensReading?=null, stock:FilmStock=FilmStock.DAILY, grainEnabled:Boolean=true,
                            rotation:Int?=null, exposure:EvRange?=null, exposureIndex:Int=0) {
        startedAt=SystemClock.elapsedRealtime()
        capture=JSONObject().apply {
            put("app","Hikari ${BuildConfig.VERSION_NAME}")
            if(preview!=null) {
                put("previewPhysical",preview.physical ?: JSONObject.NULL)
                put("previewMm",preview.mm)
                put("previewZoom",preview.ratio)
            }
            put("side",if(front) "front" else "back")
            put("retouch",retouch)
            put("mode","quality")
            put("film",stock.id)
            put("grain",grainEnabled)
            rotation?.let { put("rotationDegrees",it*90) }
            exposure?.let {
                put("evIndex",exposureIndex)
                put("evStep",it.step)
                put("ev",it.ev(exposureIndex))
            }
            zoom?.let {
                put("zoom",it.zoomRatio)
                put("minZoom",it.minZoomRatio)
                put("maxZoom",it.maxZoomRatio)
            }
        }
    }

    @Synchronized fun onStarted() {
        capture?.put("startCallbackMs",SystemClock.elapsedRealtime()-startedAt)
    }

    @Synchronized override fun onCaptureCompleted(
        session:CameraCaptureSession, request:CaptureRequest, result:TotalCaptureResult
    ) {
        val intent=request.get(CaptureRequest.CONTROL_CAPTURE_INTENT)
        val still=intent==CaptureRequest.CONTROL_CAPTURE_INTENT_STILL_CAPTURE
        if (!still && intent!=CaptureRequest.CONTROL_CAPTURE_INTENT_PREVIEW) return
        val optics=runCatching {
            LensReading(result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID),
                result.get(CaptureResult.LENS_FOCAL_LENGTH), result.get(CaptureResult.LENS_APERTURE),
                if (Build.VERSION.SDK_INT>=30) result.get(CaptureResult.CONTROL_ZOOM_RATIO) else null)
        }.getOrNull() ?: return
        if (!still) {
            val now=SystemClock.elapsedRealtime()
            if (previous!=optics || now-lastPreviewAt>=100) {
                previous=optics
                lastPreviewAt=now
                onPreview(optics)
            }
            return
        }
        val data=capture ?: return
        runCatching {
            data.put("camera",session.device.id)
            data.put("physical",optics.physical ?: JSONObject.NULL)
            data.put("mm",optics.mm)
            data.put("aperture",optics.aperture)
            data.put("reportedZoom",optics.ratio)
            data.put("reportedEvIndex",result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION))
            data.put("iso",result.get(CaptureResult.SENSOR_SENSITIVITY))
            data.put("exposureNs",result.get(CaptureResult.SENSOR_EXPOSURE_TIME))
            data.put("focusState",result.get(CaptureResult.CONTROL_AF_STATE))
            data.put("nrMode",result.get(CaptureResult.NOISE_REDUCTION_MODE))
        }
    }

    @Synchronized fun finish():String? {
        val data=capture ?: return null
        capture=null
        data.put("jpegCallbackMs",SystemClock.elapsedRealtime()-startedAt)
        return data.toString()
    }
}
