package studio.hikari.camera

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class PaperTest {
    private val printer = Printer(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test fun seedChangesMidtoneTextureButLeavesBlackAndPaperWhiteQuiet() {
        val raw=Bitmap.createBitmap(384,128,Bitmap.Config.ARGB_8888)
        val levels=intArrayOf(0,150,255)
        for (x in 0 until 384) {
            val v=levels[x/128]
            for (y in 0 until 128) raw.setPixel(x,y,Color.rgb(v,v,v))
        }
        val prints=listOf(.24f,.82f).map { printer.develop(raw,emptyList(),false,it,192) }
        val rms=levels.indices.map { i ->
            var sum=0.0
            for (x in 24 until 104) for (y in 24 until 104) {
                val a=Color.green(prints[0].getPixel(i*128+x,y))
                val b=Color.green(prints[1].getPixel(i*128+x,y))
                sum+=(a-b)*(a-b)
            }
            sqrt(sum/6400)
        }
        assertTrue("Grain RMS at black, grey, white: $rms",rms[1] in .5..4.0 && rms[0]<rms[1]*.5 && rms[2]<rms[1]*.6)
    }

    @Test fun brightBorderAffectsOnlyNearbyShadowAndStaysWarm() {
        val raw=Bitmap.createBitmap(256,192,Bitmap.Config.ARGB_8888)
        raw.eraseColor(Color.rgb(45,45,45))
        val control=printer.develop(raw,emptyList(),false,.35f,128)
        for(x in 128 until 256) for(y in 0 until 192) raw.setPixel(x,y,Color.WHITE)
        val print=printer.develop(raw,emptyList(),false,.35f,128)
        fun difference(x:Int,c:(Int)->Int)=(20 until 172).map { y ->
            c(print.getPixel(x,y))-c(control.getPixel(x,y))
        }.average()
        val warm=difference(126,Color::red)
        val cool=difference(126,Color::blue)
        assertTrue("Near-edge red=$warm blue=$cool",warm>cool+.5 && warm in 1.0..14.0)
        assertTrue(abs(difference(100,Color::red))<.1)
    }
}
