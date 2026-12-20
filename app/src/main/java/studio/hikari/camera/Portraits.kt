package studio.hikari.camera

import android.graphics.Bitmap
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

// All coordinates use the upright, unmirrored image. The renderer mirrors only the display.
internal data class Portrait(
    val box: FloatArray, val eyes: FloatArray,
    val detail: FloatArray, // lip centre xy, fill, landmark confidence
    val light: FloatArray = FloatArray(4) // side imbalance, two eye shadow lifts, amber correction
)

internal class Portraits : AutoCloseable {
    private val detector by lazy {
        FaceDetection.getClient(FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(.08f).build())
    }

    fun locate(bitmap: Bitmap): List<Portrait> {
        val scale = minOf(1f, 1200f / max(bitmap.width, bitmap.height))
        val width = (bitmap.width * scale).roundToInt()
        val height = (bitmap.height * scale).roundToInt()
        val image = Bitmap.createScaledBitmap(bitmap, width, height, true)
        try {
            val faces = Tasks.await(detector.process(InputImage.fromBitmap(image, 0)))
            return faces.sortedByDescending { it.boundingBox.width() }.take(6).mapNotNull { face ->
                val rect = face.boundingBox
                val x = rect.exactCenterX()
                val y = rect.exactCenterY()
                val rx = rect.width() * .47f
                val ry = rect.height() * .52f
                if (rx < 20f || ry < 20f || x !in 0f..width.toFloat() || y !in 0f..height.toFloat()) return@mapNotNull null
                fun read(type: Int) = face.getLandmark(type)?.position
                val left = read(FaceLandmark.LEFT_EYE)
                val right = read(FaceLandmark.RIGHT_EYE)
                val mouth = read(FaceLandmark.MOUTH_BOTTOM)
                val valid = left != null && right != null && mouth != null && abs(face.headEulerAngleY)<30f && rx>42f
                fun nx(v: Float?) = ((v ?: x) - x) / rx
                fun ny(v: Float?) = ((v ?: y) - y) / ry
                PortraitMeter.measure(image,floatArrayOf(x/width,y/height,rx/width,ry/height),
                    floatArrayOf(nx(left?.x),ny(left?.y),nx(right?.x),ny(right?.y)),
                    floatArrayOf(nx(mouth?.x),ny(mouth?.y)-.085f),valid)
            }
        } catch (e: Exception) {
            Log.w("Portraits", "Face analysis unavailable", e)
            return emptyList()
        } finally {
            if (image !== bitmap) image.recycle()
        }
    }
    override fun close() = detector.close()
}
