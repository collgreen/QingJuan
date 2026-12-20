package studio.hikari.camera

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Offline proofing on an explicitly selected debug emulator. No photos in the test APK. */
class SampleReplay {
    @Test fun replay() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("proof")=="true")
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(ctx.cacheDir,"proof")
        val config=File(dir,"replay.json")
        val jobs=JSONArray(config.readText())
        Portraits().use { detector ->
            for(i in 0 until jobs.length()) {
                val job=jobs.getJSONObject(i)
                val stock=FilmStock.fromId(job.optString("film"))
                require(!job.has("film") || job.getString("film")==stock.id)
                val printer=Printer(ctx,stock)
                val input=File(dir,"in$i.jpg")
                val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(input)) { decoder,info,_->
                    val edge=job.optInt("edge",0)
                    val size=info.size
                    val long=maxOf(size.width,size.height)
                    if (edge in 1 until long) decoder.setTargetSize(size.width*edge/long,size.height*edge/long)
                    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                }
                try {
                    val started=android.os.SystemClock.elapsedRealtime()
                    val faces=if(job.getBoolean("retouch")) detector.locate(bitmap) else emptyList()
                    val detected=android.os.SystemClock.elapsedRealtime()
                    val frame=printer.develop(bitmap,faces,job.getBoolean("mirror"),job.getDouble("seed").toFloat(),
                        grainEnabled=job.optBoolean("grain",true))
                    try {
                        Log.i("HikariProof","$i: ${frame.width} x ${frame.height}, faces ${faces.size}, detect ${detected-started}, render ${android.os.SystemClock.elapsedRealtime()-detected}")
                        File(dir,"out$i.jpg").outputStream().use { check(frame.compress(Bitmap.CompressFormat.JPEG,98,it)) }
                    } finally { frame.recycle() }
                } finally { bitmap.recycle(); input.delete() }
            }
        }
        config.delete()
    }
}
