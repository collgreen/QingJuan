package studio.hikari.camera

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES30.*
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class StockTest {
    @Test fun previewSwitchesAndReusesPrintsWithoutLeakingIntoTheNextShot() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val chart=Bitmap.createBitmap(256,128,Bitmap.Config.ARGB_8888)
        val colours=intArrayOf(Color.rgb(67,134,231),Color.rgb(129,151,52),Color.rgb(210,70,45),Color.rgb(193,134,117))
        for (x in 0 until 256) for (y in 0 until 128) chart.setPixel(x,y,colours[x/64])
        val prints=FilmStock.entries.associateWith { Printer(ctx,it).develop(chart,emptyList(),false,.23f,256) }
        val sky=prints.mapValues { (_,img) -> (10..110).map { Color.red(img.getPixel(32,it)) }.average() }
        val leaf=prints.mapValues { (_,img) -> (10..110).map { Color.green(img.getPixel(94,it)) }.average() }
        assertTrue("Warm and vivid prints are too close: $sky",sky.getValue(FilmStock.PORTRA)>sky.getValue(FilmStock.ULTRAMAX)+10)
        assertTrue("Green response missing: $leaf",leaf.getValue(FilmStock.C200)>leaf.getValue(FilmStock.DAILY)+8)
        offscreen(256,128) {
            val gl=FilmGl(ctx)
            glViewport(0,0,256,128)
            val buffer=ByteBuffer.allocateDirect(256*128*4)
            val preview=Bitmap.createBitmap(256,128,Bitmap.Config.ARGB_8888)
            for (stock in FilmStock.entries + FilmStock.entries.reversed()) {
                gl.select(stock)
                gl.draw(chart,emptyList(),floatArrayOf(0f,0f,1f,1f),.23f)
                buffer.rewind()
                glReadPixels(0,0,256,128,GL_RGBA,GL_UNSIGNED_BYTE,buffer)
                buffer.rewind()
                preview.copyPixelsFromBuffer(buffer)
                assertTrue("Stale print after switching to $stock",preview.sameAs(prints.getValue(stock)))
                val pixels=(0..3).map { preview.getPixel(32+it*64,64) }
                if (stock==FilmStock.SILVER) {
                    assertTrue(pixels.all { Color.green(it)==Color.red(it) && Color.red(it)==Color.blue(it) })
                    assertTrue(pixels.distinct().size>=3)
                } else assertTrue(Color.blue(pixels[0])>Color.red(pixels[0])+45)
                // Toggle on the existing GL program. Two seeds should now give identical prints.
                fun clean(seed:Float):Bitmap {
                    gl.draw(chart,emptyList(),floatArrayOf(0f,0f,1f,1f),seed,grainEnabled=false)
                    buffer.rewind()
                    glReadPixels(0,0,256,128,GL_RGBA,GL_UNSIGNED_BYTE,buffer)
                    buffer.rewind()
                    return Bitmap.createBitmap(256,128,Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(buffer) }
                }
                val noGrain=clean(.23f)
                assertTrue("Residual grain: $stock",noGrain.sameAs(clean(.68f)))
                assertFalse("Grain toggle has no effect: $stock",noGrain.sameAs(preview))
            }
        }
    }
}
