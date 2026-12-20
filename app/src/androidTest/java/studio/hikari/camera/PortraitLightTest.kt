package studio.hikari.camera

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class PortraitLightTest {
    private val printer = Printer(InstrumentationRegistry.getInstrumentation().targetContext)
    private val eyes = floatArrayOf(-.45f,-.18f,.45f,-.18f)
    private val mouth = floatArrayOf(0f,.56f)
    private val box = floatArrayOf(.5f,.5f,.22f,.25f)
    private fun scene(background: Int, left: Int, right: Int=left): Bitmap {
        val image=Bitmap.createBitmap(400,400,Bitmap.Config.ARGB_8888)
        image.eraseColor(background)
        for (y in 100 until 300) for(x in 112 until 288) image.setPixel(x,y,if(x<200) left else right)
        return image
    }
    private fun measure(input:Bitmap, aligned:Boolean=true) = PortraitMeter.measure(input,box,eyes,mouth,aligned)
    private fun render(input:Bitmap,vararg faces:Portrait) = printer.develop(input,faces.toList(),false,.42f,200)
    private fun Bitmap.mean(x:Int,y:Int,channel:(Int)->Int=Color::green) =
        (-5..5).flatMap { j -> (-5..5).map { i -> channel(getPixel(x+i,y+j)) } }.average()

    @Test fun windowLiftsTheSameFaceButWhiteClothesDoNot() {
        val skin=Color.rgb(170,124,110)
        val dim=scene(Color.DKGRAY,skin)
        val front=measure(dim)
        for(y in 300 until 400) for(x in 0 until 400) dim.setPixel(x,y,Color.WHITE)
        assertEquals(front.detail[2],measure(dim).detail[2],.001f)
        val window=scene(Color.WHITE,skin)
        val back=measure(window)
        val lit=render(window,back)
        val plain=render(window)
        val gain=lit.mean(160,218)-render(dim,front).mean(160,218)
        assertTrue("Window response $gain",gain in 5.0..14.0)
        assertEquals(plain.getPixel(68,190),lit.getPixel(68,190))
        assertEquals(plain.getPixel(200,325),lit.getPixel(200,325))
        assertTrue(measure(scene(Color.WHITE,Color.rgb(24,18,16))).detail[2]<.003f)
        assertTrue(measure(scene(Color.WHITE,Color.rgb(253,222,208))).detail[2]<.003f)
    }

    @Test fun fillPreservesSideLightAndRelievesJustTheShadedSocket() {
        val image=scene(Color.GRAY,Color.rgb(156,112,100),Color.rgb(198,151,137))
        for (y in 192..203) for (x in 143..177) image.setPixel(x,y,Color.rgb(123,80,66))
        val face=measure(image)
        val plain=render(image)
        val lit=render(image,face)
        fun delta(x:Int,y:Int)=lit.mean(x,y)-plain.mean(x,y)
        val dark=delta(160,218)
        val bright=delta(240,218)
        val socket=delta(160,199)
        assertTrue("Cheeks $dark / $bright, socket $socket",dark>bright+3 && socket>dark+1)
        assertTrue(lit.mean(240,218)>lit.mean(160,218)+20)
        assertTrue(delta(160,182)<socket-3)
        val duplicate=render(image,face,face)
        assertTrue("Overlapping faces must not stack",duplicate.sameAs(lit))
    }

    @Test fun amberCastEasesOnSkinWithoutRecolouringTheLips() {
        val amber=scene(Color.GRAY,Color.rgb(195,143,88))
        val face=measure(amber)
        val raw=render(amber,face.copy(light=FloatArray(4)))
        val corrected=render(amber,face)
        fun change(x:Int,y:Int)=corrected.mean(x,y,Color::blue)-raw.mean(x,y,Color::blue)
        assertTrue("Warmth correction ${change(160,218)}",change(160,218) in 2.0..11.0)
        assertTrue(abs(change(200,256))<.3 && abs(change(160,182))<.3)
        assertTrue(corrected.mean(160,218)>corrected.mean(160,218,Color::blue)+25)
        val profile=measure(amber,false)
        assertTrue(profile.light.all { it==0f } && profile.detail[2]<.02f && profile.detail[3]==0f)
    }

    @Test fun tiledPortraitMatchesWholePrintThroughJawAndMirroring() {
        val skin=Color.rgb(164,124,108)
        val input=scene(Color.WHITE,skin)
        val face=measure(input)
        input.eraseColor(skin)
        val reference=printer.develop(input,listOf(face),false,.42f,400)
        val tiled=printer.develop(input,listOf(face),true,.42f,64)
        val plain=render(input)
        assertTrue("Jaw should reach into the last partially covered tile",reference.mean(200,321)>plain.mean(200,321)+.6)
        var maximum=0
        for (y in 0 until 400) for(x in 0 until 400) {
            val a=reference.getPixel(x,y)
            val b=tiled.getPixel(399-x,y)
            for (shift in 0..16 step 8) maximum=maxOf(maximum,abs((a shr shift and 255)-(b shr shift and 255)))
        }
        assertTrue("Tiling error $maximum",maximum<=3)
    }

    @Test fun lostLandmarksCannotMoveTheEyeCorrectionToTheNose() {
        val preview=PreviewFaces()
        val face=Portrait(box,eyes,floatArrayOf(0f,.56f,.05f,1f),floatArrayOf(.01f,.021f,0f,.02f))
        preview.update(listOf(face),0,50)
        val before=preview.at(250).single()
        preview.update(listOf(Portrait(box,FloatArray(4),FloatArray(4))),200,250)
        val after=preview.at(250).single()
        assertArrayEquals(before.eyes,after.eyes,0f)
        assertArrayEquals(before.light,after.light,.00001f)
        assertArrayEquals(before.detail,after.detail,.00001f)
        assertTrue(preview.at(350).single().light[1] in .009f.. .012f)
        assertTrue(preview.at(450).single().light.all { it==0f })
    }
}
