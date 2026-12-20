package studio.hikari.camera

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpticsTest {
    private val rear=LensProfile("RMX5200",false)
    private val ultra=LensReading("3",2.31f,2f,.67f)
    private val main=LensReading("2",5f,1.8f,1f)
    private val tele=LensReading("4",15.38f,2.6f,3f)

    @Test fun reportsActualModuleAcrossTheFiveReferenceShots() {
        assertEquals(Optic.ULTRA,rear.identify(ultra))
        assertEquals(Optic.MAIN,rear.identify(main))
        assertEquals(Optic.MAIN,rear.identify(main.copy(ratio=2f)))
        assertEquals(Optic.TELE,rear.identify(tele))
        assertEquals(Optic.FRONT,LensProfile("RMX5200",true).identify(LensReading(null,3.23f,2.4f,1f)))
        assertEquals(listOf("0.67×","1×","2×","3×"),zoomStops(false,.67f,20f).map(::zoomTitle))
        assertEquals(listOf(1f),zoomStops(false,1f,1f))
    }
    @Test fun aThreeTimesShotCanFallBackToMainEvenAfterTelePreview() {
        val shot="""{"previewPhysical":"4","previewMm":15.38,"zoom":3,"physical":"2","mm":5,"aperture":1.8,"reportedZoom":3}"""
        assertEquals("主摄 · 3×",shotCaption(shot,rear))
        assertEquals("3×",shotCaption("""{"zoom":3,"previewPhysical":"4"}""",rear))
        assertNull(shotCaption(null,rear))
    }
    @Test fun noPhysicalLensGuessOnConflictingMetadataOrAnotherDevice() {
        assertNull(rear.identify(tele.copy(physical="2")))
        assertEquals("15.38 mm",LensProfile("other",false).label(tele))
        assertNull(rear.identify(LensReading(null,null,null,3f)))
        assertEquals(Optic.TELE,rear.identify(tele.copy(physical=null)))
    }
    @Test fun filtersStalePreviewAndTransientPhysicalSwitch() {
        val p=PreviewOptics(rear)
        repeat(2) { p.accept(ultra,.67f) }
        assertEquals("超广角",p.label)
        p.reset()
        repeat(2) { p.accept(ultra,3f) }
        assertNull(p.label)
        repeat(2) { p.accept(tele,3f) }
        assertEquals("长焦",p.label)
        p.accept(main.copy(ratio=3f),3f)
        assertEquals("长焦",p.label)
        p.accept(main.copy(ratio=3f),3f)
        assertEquals("主摄",p.label)
    }
}
