package studio.hikari.camera

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.opengl.GLES30.*
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.system.measureNanoTime

/** Explicit tool only: same input, face boxes, tile size and GL synchronization for each shader. */
class RendererBenchmark {
    @Test fun compare() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("bench")=="true")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.cacheDir,"bench")
        val jobs = JSONArray(File(dir,"jobs.json").readText())
        val versions = args.getString("versions","040,041,current").split(',')
        val log = File(dir,"ms.csv")
        log.writeText("scene,version,pixels,faces,preview_median_ms,develop_ms\n")
        Portraits().use { detector ->
            for (i in 0 until jobs.length()) {
                val job = jobs.getJSONObject(i)
                val file = File(dir,"$i.jpg")
                val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d,_,_ ->
                    d.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                }
                val preview = Bitmap.createScaledBitmap(src,720,960,true)
                val faces = if (job.getBoolean("retouch")) detector.locate(src) else emptyList()
                val front = job.getBoolean("mirror")
                val view = if (front) floatArrayOf(1f,1f,-1f,-1f) else floatArrayOf(0f,1f,1f,-1f)
                for (k in versions.indices) {
                    val version = versions[(i+k)%versions.size]
                    val create = {
                        if (version=="current") FilmGl(ctx) else FilmGl(
                            { name -> File(dir,"$version/$name").readBytes() },
                            if (version=="040") listOf("daylight" to 33) else listOf("negative" to 33,"paper" to 65)
                        )
                    }
                    val frame = offscreen(720,960) {
                        if (i==0 && k==0) File(dir,"gpu.txt").writeText(glGetString(GL_RENDERER))
                        val film = create()
                        glViewport(0,0,720,960)
                        fun draw() { film.draw(preview,faces,view,.23f); glFinish() }
                        repeat(3) { draw() }
                        List(15) { measureNanoTime { draw() } }.sorted()[7]
                    }
                    val printer = when (version) {
                        "current" -> Printer(ctx)
                        "042", "050", "060" -> Printer(create)
                        else -> Printer(create,13.0)
                    }
                    val seed=job.getDouble("seed").toFloat()
                    val result:Bitmap
                    val print = measureNanoTime { result = printer.develop(src,faces,front,seed) }
                    result.recycle()
                    log.appendText("$i,$version,${src.width*src.height},${faces.size},${frame/1e6},${print/1e6}\n")
                }
                if (preview!==src) preview.recycle()
                src.recycle()
                file.delete()
            }
        }
    }
}
