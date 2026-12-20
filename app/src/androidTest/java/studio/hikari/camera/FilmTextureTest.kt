package studio.hikari.camera

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES30.*
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.sqrt

class FilmTextureTest {
    // Render part of a 12 MP image through the production shader. At thumbnail
    // resolution, area integration would hide both repetition and dye noise.
    private fun patch(level: Int, seed: Float, ox: Int=0, oy: Int=0, grain:Boolean=true): Bitmap {
        val w=704
        val h=192
        val image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.rgb(level,level,level))
        offscreen(w,h) {
            val film=FilmGl(InstrumentationRegistry.getInstrumentation().targetContext)
            glViewport(0,0,w,h)
            film.draw(image,emptyList(),floatArrayOf(0f,0f,1f,1f),seed,ox,oy,3072,4096,grainEnabled=grain)
            val data=ByteBuffer.allocateDirect(w*h*4)
            glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,data)
            check(glGetError()==GL_NO_ERROR)
            image.copyPixelsFromBuffer(data)
        }
        return image
    }

    @Test fun disablingGrainLeavesThePrintButRemovesSeedDependentTexture() {
        val clean=patch(132,.41f,grain=false)
        val other=patch(132,.78f,grain=false)
        val textured=patch(132,.41f)
        assertTrue(clean.sameAs(other) && !clean.sameAs(textured))
        val g=Color.green(clean.getPixel(0,0))
        var sum=0L
        for (y in 0 until clean.height) for (x in 0 until clean.width) {
            assertTrue(abs(Color.green(clean.getPixel(x,y))-g)<=1)
            sum+=Color.green(textured.getPixel(x,y))
        }
        assertTrue(abs(sum.toDouble()/clean.width/clean.height-g)<2.0)
    }

    @Test fun grainHasLocalStructureWithoutARepeatedTile() {
        val pic=patch(132,.41f)
        val w=pic.width
        val colors=IntArray(w*pic.height)
        pic.getPixels(colors,0,w,0,0,w,pic.height)
        val values=DoubleArray(colors.size) { i ->
            val c=colors[i]
            Color.red(c)*.213+Color.green(c)*.715+Color.blue(c)*.072
        }
        val mean=values.average()
        val variance=values.sumOf { (it-mean)*(it-mean) }/values.size
        fun correlation(dx:Int,dy:Int=0):Double {
            var sum=0.0
            var count=0
            for(y in 0 until pic.height-dy) for(x in 0 until w-dx) {
                val offset=y*w+x
                sum+=(values[offset]-mean)*(values[offset+dx+dy*w]-mean)
                count++
            }
            return sum/(count*variance)
        }
        val neighbour=correlation(1)
        val repeats=listOf(correlation(248),correlation(249),correlation(256),correlation(512),correlation(248,92))
        Log.i("FilmTexture","mid SD=${sqrt(variance)}, adjacent=$neighbour, repeats=$repeats")
        assertTrue(sqrt(variance) in 5.0..11.5)
        assertTrue(neighbour in .15.. .55)
        assertTrue(repeats.all { abs(it)<.055 })
    }

    @Test fun densityLimitsWhiteAndKeepsTextureContinuousAcrossTiles() {
        val one=patch(132,.57f)
        val two=patch(132,.57f,491,65)
        val bright=patch(248,.57f)
        var worst=0
        var white=0.0
        var redBlue=0.0
        for(y in 0 until 120) for(x in 0 until 200) {
            val a=one.getPixel(x+491,y+65)
            val b=two.getPixel(x,y)
            val c=bright.getPixel(x,y)
            for (shift in 0..16 step 8) worst=maxOf(worst,abs((a shr shift and 255)-(b shr shift and 255)))
            white+=abs(Color.green(c)-249)
            redBlue+=abs(Color.red(a)-Color.blue(a))
        }
        assertTrue("Shifted tile mismatch $worst",worst<=1)
        assertTrue("White grain too strong: ${white/24000}",white/24000<3.5)
        assertTrue("Dye separation: ${redBlue/24000}",redBlue/24000 in 1.0..10.0)
    }
}
