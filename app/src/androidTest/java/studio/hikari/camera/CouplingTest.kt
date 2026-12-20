package studio.hikari.camera

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CouplingTest {
    private val printer=Printer(InstrumentationRegistry.getInstrumentation().targetContext)

    // The centre stripe stays identical even when the surrounding colour changes.
    private fun stripe(left:Int, right:Int):Bitmap {
        val raw=Bitmap.createBitmap(160,128,Bitmap.Config.ARGB_8888)
        for (x in 0 until 160) for (y in 0 until 128) raw.setPixel(x,y,if(x<80) left else right)
        return printer.develop(raw,emptyList(),false,.41f,80)
    }
    private fun Bitmap.mean(x:Int, channel:(Int)->Int=Color::green) =
        (16 until 112).map { y -> channel(getPixel(x,y)) }.average()

    @Test fun midtonesSeparateLocallyWithoutOutliningASilhouette() {
        val grey=Color.rgb(133,133,133)
        val low=stripe(grey,Color.rgb(98,98,98))
        val high=stripe(grey,Color.rgb(168,168,168))
        val hard=stripe(grey,Color.BLACK)
        val flat=stripe(grey,grey)
        val gain=low.mean(79)-high.mean(79)
        assertTrue("Local response $gain",gain in 3.0..11.0)
        assertTrue(abs(hard.mean(79)-flat.mean(79))<.25)
        assertTrue(abs(low.mean(65)-high.mean(65))<.25)
    }

    @Test fun equalLumaNeighboursAffectColourAtTheBoundaryOnly() {
        val grey=Color.rgb(132,132,132)
        val warm=stripe(grey,Color.rgb(178,123,86))
        val cool=stripe(grey,Color.rgb(86,141,178))
        fun shift(x:Int) = (warm.mean(x,Color::red)-warm.mean(x,Color::blue))-
            (cool.mean(x,Color::red)-cool.mean(x,Color::blue))
        assertTrue("Colour response ${shift(79)}",shift(79) in 1.0..8.0)
        assertTrue(abs(shift(65))<.25)
    }
}
