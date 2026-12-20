package studio.hikari.camera

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.roundToInt

/** All values are measured in the detector's upright image, once per detected face. */
internal object PortraitMeter {
    private fun ramp(low: Float, high: Float, v: Float): Float {
        val t = ((v-low)/(high-low)).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }

    fun measure(image: Bitmap, box: FloatArray, eyes: FloatArray, mouth: FloatArray, reliable: Boolean): Portrait {
        val cx = box[0]*image.width
        val cy = box[1]*image.height
        val rx = box[2]*image.width
        val ry = box[3]*image.height
        val midX = (eyes[0]+eyes[2])*.5f
        val midY = (eyes[1]+eyes[3])*.5f
        val dx = mouth[0]-midX
        val dy = mouth[1]-midY
        val aligned = reliable && dy in .38f..1.12f && abs(dx)<.55f &&
            abs(eyes[0]-eyes[2]) in .43f..1.45f && abs(eyes[1]-eyes[3])<.52f
        val yellow = FloatArray(30)
        var samples = 0
        fun luminance(pixel: Int) = (.213f*Color.red(pixel)+.715f*Color.green(pixel)+.072f*Color.blue(pixel))/255f
        fun pixel(x: Float, y: Float): Int? {
            val px = (cx+x*rx).roundToInt()
            val py = (cy+y*ry).roundToInt()
            if (px !in 0 until image.width || py !in 0 until image.height) return null
            return image.getPixel(px,py)
        }
        // A robust patch statistic avoids letting a single eyelash, highlight or blemish set the exposure.
        fun patch(x: Float, y: Float, sx: Float, sy: Float, cheek: Boolean=false): Float? {
            val levels = FloatArray(15)
            var n = 0
            for (j in -1..1) for (i in -2..2) {
                val p = pixel(x+i*sx,y+j*sy) ?: continue
                val l = luminance(p)
                levels[n++] = l
                if (cheek && l in .17f.. .86f && Color.red(p)>Color.green(p)+8) {
                    yellow[samples++] = (Color.green(p)-Color.blue(p))/255f
                }
            }
            if (n<8) return null
            levels.sort(0,n)
            return levels[n/2]
        }
        val a = if (aligned) patch(eyes[0]+dx*.48f,eyes[1]+dy*.48f,.065f,.075f,true) else null
        val b = if (aligned) patch(eyes[2]+dx*.48f,eyes[3]+dy*.48f,.065f,.075f,true) else null
        if (a==null || b==null) {
            // A profile, occlusion or very small face gets a modest fill only.
            val level = patch(0f,0f,.2f,.32f) ?: 0f
            val fill = .019f*ramp(.09f,.27f,level)*(1f-ramp(.32f,.67f,level))
            return Portrait(box,eyes,floatArrayOf(mouth[0],mouth[1],fill,0f))
        }
        val level = (a+b)*.5f
        // Meter above and to either side, excluding white collars. Don't clamp
        // missing samples to the edge: one bright border must not become a window.
        val ambient = FloatArray(34)
        var n = 0
        for (radius in floatArrayOf(1.36f,1.78f)) {
            for (i in -4..4) pixel(radius*i*.23f,-radius)?.let { ambient[n++]=luminance(it) }
            for (i in -2..1) {
                pixel(-radius,i*.42f)?.let { ambient[n++]=luminance(it) }
                pixel(radius,i*.42f)?.let { ambient[n++]=luminance(it) }
            }
        }
        ambient.sort(0,n)
        val light = if (n>=10) ambient[n*2/3] else level
        val window = ramp(.085f,.30f,light-level)*ramp(.55f,.82f,light)
        val usable = ramp(.09f,.27f,level)*(1f-ramp(.63f,.83f,level))
        val fill = usable*(.006f+.027f*(1f-ramp(.32f,.68f,level)) +
            .031f*window*(1f-ramp(.54f,.70f,level)))
        // Only lift the shaded side. The two sockets are metered independently
        // against the adjacent cheek, never against the brightest face in frame.
        val imbalance = (b-a).coerceIn(-.18f,.18f)*.20f*usable
        fun socket(i: Int, cheek: Float): Float {
            val under = patch(eyes[i]+dx*.23f,eyes[i+1]+dy*.23f,.053f,.034f) ?: return 0f
            return usable*.029f*ramp(.035f,.146f,cheek-under)*ramp(.13f,.28f,under)
        }
        yellow.sort(0,samples)
        val amber = if (samples>=14) .024f*ramp(.092f,.205f,yellow[samples/2]) else 0f
        return Portrait(box,eyes,floatArrayOf(mouth[0],mouth[1],fill,1f),
            floatArrayOf(imbalance,socket(0,a),socket(2,b),amber))
    }
}
