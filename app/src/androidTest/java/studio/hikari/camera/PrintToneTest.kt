package studio.hikari.camera

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrintToneTest {
    private val printer = Printer(InstrumentationRegistry.getInstrumentation().targetContext)

    // Low contrast ribbing next to a white fabric. Compare phase-locked contrast,
    // so uncorrelated grain cannot compensate for missing texture.
    @Test fun lightFabricRetainsContrastAndMidGreyStaysNearTheInput() {
        val raw=Bitmap.createBitmap(320,160,Bitmap.Config.ARGB_8888)
        for(y in 0 until 160) for(x in 0 until 320) {
            val v = if(y<64) 142 else if(x%8<4) 210 else 222
            raw.setPixel(x,y,Color.rgb(v,v,v))
        }
        val print=printer.develop(raw,emptyList(),false,.22f,320)
        fun average(y:Int,offset:Int) = (0 until 40).map { Color.green(print.getPixel(it*8+offset,y)) }.average()
        val mid=average(32,2)
        val contrast=(average(120,6)-average(120,2))/12.0
        Log.i("PrintToneTest","grey=$mid contrast=$contrast")
        assertTrue("Grey level $mid, contrast $contrast",abs(mid-142)<7 && contrast in .94..1.14)
    }

    @Test fun fineGreyLinesSurviveNearWhite() {
        val raw=Bitmap.createBitmap(256,128,Bitmap.Config.ARGB_8888)
        for(x in 0 until 256) for(y in 0 until 128) {
            val c = if(x%16<4) 235 else 249
            raw.setPixel(x,y,Color.rgb(c,c,c))
        }
        val print = printer.develop(raw,emptyList(),false,.22f,256)
        val delta=(0 until 16).map { Color.green(print.getPixel(it*16+9,56))-Color.green(print.getPixel(it*16+2,56)) }.average()
        assertTrue("14-level line became $delta",delta in 12.0..16.0)
    }

    @Test fun daylightSeparatesNeutralShadowsAndPreservesNearWhiteAndSkin() {
        val colors = listOf(Color.BLACK, Color.rgb(18,18,18), Color.rgb(35,35,35),
            Color.rgb(55,55,55), Color.rgb(90,90,90), Color.rgb(165,165,165),
            Color.rgb(240,240,240), Color.WHITE, Color.rgb(189,139,112), Color.rgb(69,133,216))
        val input = Bitmap.createBitmap(colors.size*48,48,Bitmap.Config.ARGB_8888)
        for (x in 0 until input.width) for (y in 0 until input.height) input.setPixel(x,y,colors[x/48])
        val print=printer.develop(input,emptyList(),false,.4f,256)
        val patches=colors.indices.map { i ->
            val values=(12..35).map { x -> print.getPixel(i*48+x,24) }
            listOf(values.map(Color::red).average(),values.map(Color::green).average(),values.map(Color::blue).average())
        }
        val neutrals=patches.take(8)
        for (c in 0..2) assertTrue(neutrals.zipWithNext().all { (a,b) -> a[c]<b[c] })
        assertTrue(neutrals.first()[2]>neutrals.first()[0])
        assertTrue(neutrals.last().let { it.max()-it.min()<2 && it.min()>248 })
        val (r,g,b)=patches[8]
        assertTrue("Warm patch shifted: $r $g $b",r>g && g>b && abs(g-139)<12 && abs((r-g)-50)<12)
        val sky=patches[9]
        assertTrue(sky[2]-sky[1]>45 && sky[1]-sky[0]>42)
    }
}
