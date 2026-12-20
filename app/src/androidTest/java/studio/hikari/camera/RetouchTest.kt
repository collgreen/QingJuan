package studio.hikari.camera

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class RetouchTest {
    private val face = Portrait(floatArrayOf(.5f,.5f,.43f,.48f),floatArrayOf(-.4f,-.2f,.4f,-.2f),floatArrayOf(0f,.45f,.06f,1f))
    private val printer = Printer(InstrumentationRegistry.getInstrumentation().targetContext)
    private val patch = Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888).apply {
        for(y in 0 until height) for(x in 0 until width) {
            val value = if((x+y)%2==0) 5 else -5
            setPixel(x,y,Color.rgb(153+value,114+value,98+value))
        }
    }
    private fun compare(samples:List<Portrait>):Pair<Double,Double> {
        val pic = printer.develop(patch,samples,false,.2f,128)
        var brightness=0.0
        var detail=0.0
        for(y in 64..77) for(x in 48..79) {
            val green = Color.green(pic.getPixel(x,y))
            brightness+=green
            detail+=green*(if((x+y)%2==0) 1 else -1)
        }
        pic.recycle()
        return brightness/448 to detail/448
    }
    @Test fun oneLostDetectionDoesNotFlash() {
        val preview=PreviewFaces()
        for(t in 0L..1000L step 200L) preview.update(listOf(face),t,t+60)
        val before=compare(preview.at(1250)).first
        preview.update(emptyList(),1200,1260)
        val after=compare(preview.at(1266)).first
        assertTrue("Cheek jump after one miss = ${abs(before-after)} /255",abs(before-after)<1.5)
        assertTrue("Stale face must expire",preview.at(1900).isEmpty())
    }
    @Test fun delayedDetectionDoesNotCutOffMidFrame() {
        val preview=PreviewFaces()
        for(t in 0L..1000L step 200L) preview.update(listOf(face),t,t+90)
        val before=compare(preview.at(1348)).first
        val after=compare(preview.at(1364)).first
        assertTrue("Cheek jump after delay = ${abs(before-after)} /255",abs(before-after)<1.5)
    }
    @Test fun cheekKeepsFineDetail() {
        val original=compare(emptyList()).second
        val treated=compare(listOf(face)).second
        assertTrue("Fine pattern retention = ${treated / original}", treated/original > .9)
    }

    @Test fun delayedSampleCannotReviveExpiredTrack() {
        val preview=PreviewFaces()
        preview.update(listOf(face),0,50)
        assertTrue(preview.at(250).isNotEmpty())
        preview.update(listOf(face),200,900)
        assertTrue(preview.at(900).isEmpty())
    }

    @Test fun newFaceAndReacquisitionEaseInFromCurrentStrength() {
        val preview=PreviewFaces()
        preview.update(listOf(face),0,60)
        assertEquals(0f,preview.at(60).single().detail[2],.0001f)
        assertEquals(.06f,preview.at(260).single().detail[2],.0001f)
        preview.update(emptyList(),200,240)
        val fading=preview.at(460).single().detail[2]
        assertTrue(fading>0 && fading<.06f)
        preview.update(listOf(face),400,460)
        assertEquals(fading,preview.at(460).single().detail[2],.0001f)
        assertEquals(.06f,preview.at(660).single().detail[2],.0001f)
    }
}
