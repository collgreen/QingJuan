package studio.hikari.camera

import android.view.Surface
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExposureTest {
    @Test fun differentCamerasUseTheirOwnStepsAndLimits() {
        val thirds=checkNotNull(EvRange.supported(-9,9,1f/3))
        val sixths=checkNotNull(EvRange.supported(-24,24,1f/6))
        assertEquals("+0.67 EV",thirds.label(2))
        assertEquals("+0.17 EV",sixths.label(1))
        assertEquals("-1 EV",thirds.label(-3))
        assertEquals("0 EV",sixths.label(0))
        val asymmetric=checkNotNull(EvRange.supported(-6,3,.5f))
        assertEquals(-3f,asymmetric.ev(-99),.001f)
        assertEquals(1.5f,asymmetric.ev(99),.001f)
        assertNull(EvRange.supported(0,0,0f))
        assertNull(EvRange.supported(-1,1,Float.NaN))
        assertNull(EvRange.supported(-9,9,0f))
    }

    @Test fun captureReportsTheSelectedEvAndOrientationEvenAcrossAHalfTurn() {
        val report=CaptureReport()
        val range=EvRange.supported(-6,6,1f/3)
        report.begin(false,true,null,rotation=Surface.ROTATION_90,exposure=range,exposureIndex=2)
        val first=JSONObject(report.finish()!!)
        report.begin(false,true,null,rotation=Surface.ROTATION_270,exposure=range,exposureIndex=-3)
        val second=JSONObject(report.finish()!!)
        assertEquals(90,first.getInt("rotationDegrees"))
        assertEquals(270,second.getInt("rotationDegrees"))
        assertEquals(2.0/3,first.getDouble("ev"),.0001)
        assertEquals(-1.0,second.getDouble("ev"),.0001)
        report.begin(true,true,null,rotation=Surface.ROTATION_0)
        assertFalse(JSONObject(report.finish()!!).has("ev"))
    }
}
