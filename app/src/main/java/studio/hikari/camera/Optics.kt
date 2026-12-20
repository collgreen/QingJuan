package studio.hikari.camera

import java.util.Locale
import kotlin.math.abs

/** Interpret reported optics, never guess which camera is active from a zoom button. */
internal enum class Optic(val title:String) {
    ULTRA("超广角"), MAIN("主摄"), TELE("长焦"), FRONT("前置")
}

internal data class LensReading(val physical:String?, val mm:Float?, val aperture:Float?, val ratio:Float?)

internal class LensProfile(private val model:String, private val front:Boolean) {
    fun identify(reading:LensReading):Optic? {
        if (front) return Optic.FRONT
        // Only this phone was measured. IDs can change across devices and firmware.
        if (!model.equals("RMX5200",ignoreCase=true) && !model.equals("realme GT 8 Pro",ignoreCase=true)) return null
        val byId = when (reading.physical) {
            "2" -> Optic.MAIN
            "3" -> Optic.ULTRA
            "4" -> Optic.TELE
            else -> null
        }
        val mm=reading.mm ?: return byId
        val aperture=reading.aperture ?: return byId
        val measured=when {
            abs(mm-2.31f)<.08f && abs(aperture-2f)<.08f -> Optic.ULTRA
            abs(mm-5f)<.1f && abs(aperture-1.8f)<.08f -> Optic.MAIN
            abs(mm-15.38f)<.15f && abs(aperture-2.6f)<.08f -> Optic.TELE
            else -> null
        }
        // A disagreement can mean a firmware remap or logical lens metadata.
        return if (byId!=null && byId!=measured) null else measured
    }

    fun label(reading:LensReading):String? = identify(reading)?.title ?: reading.mm?.takeIf { it>0f }
        ?.let { decimal(it)+" mm" }
}

private fun decimal(value:Float):String = String.format(Locale.ROOT,"%.2f",value).trimEnd('0').trimEnd('.')
internal fun zoomTitle(value:Float):String = decimal(value)+"×"

internal fun zoomStops(front:Boolean,low:Float,high:Float) = buildList {
    if (!front && low<.95f) add(low)
    add(1f)
    if (high>=2f) add(2f)
    if (!front && high>=3f) add(3f)
}

/** Require two consecutive matching preview results before changing the text. */
internal class PreviewOptics(private val profile:LensProfile) {
    private var candidate:String?=null
    private var count=0
    var label:String?=null
        private set
    var reading:LensReading?=null
        private set

    fun accept(frame:LensReading, target:Float) {
        if(frame.ratio!=null && abs(frame.ratio-target)>.015f) return
        val name=profile.label(frame)
        count=if(candidate==name) count+1 else 1
        candidate=name
        if(count>=2) {
            reading=frame
            label=name
        }
    }

    fun reset() {
        candidate=null
        count=0
        label=null
        reading=null
    }
}

// A print can use a different lens from its preview. Read only the still result here.
internal fun shotCaption(report:String?,profile:LensProfile):String? {
    if(report==null) return null
    return runCatching {
        val data=org.json.JSONObject(report)
        fun number(key:String) = data.optDouble(key).toFloat().takeIf { it.isFinite() && it>0 }
        val still=LensReading(if(data.isNull("physical")) null else data.optString("physical"),
            number("mm"),number("aperture"),number("reportedZoom"))
        listOfNotNull(profile.label(still),(still.ratio ?: number("zoom"))?.let(::zoomTitle))
            .joinToString(" · ").ifEmpty { null }
    }.getOrNull()
}
