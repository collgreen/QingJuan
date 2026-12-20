package studio.hikari.camera

import android.content.ContentValues
import android.provider.MediaStore.Images.Media
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlinx.coroutines.flow.first

@RunWith(AndroidJUnit4::class)
class PrintTest {
    private val printer = Printer(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test fun bundledDetectorFindsPortraitAndKeepsBackgroundIntact() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val raw = runner.context.assets.open("astronaut.png").use { android.graphics.BitmapFactory.decodeStream(it) }
        val faces = Portraits().use { it.locate(raw) }
        assertEquals("Expected a single face",1,faces.size)
        val face = faces.single()
        assertTrue(face.box[0] in .36f.. .53f && face.box[1] in .13f.. .31f)
        val plain = printer.develop(raw,emptyList(),false,.1f)
        val lit = printer.develop(raw,faces,false,.1f)
        var changed=0
        for(y in 50..170) for(x in 170..280) if(plain.getPixel(x,y)!=lit.getPixel(x,y)) changed++
        assertTrue("Expected local retouch",changed>1200)
        assertEquals(plain.getPixel(48,48),lit.getPixel(48,48))
        listOf(plain,lit).forEachIndexed { i,b ->
            runner.targetContext.openFileOutput("print$i.png",0).use { b.compress(Bitmap.CompressFormat.PNG,100,it) }
        }
    }

    @Test fun independentlyLightsTwoFaces() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val raw = runner.context.assets.open("astronaut.png").use { android.graphics.BitmapFactory.decodeStream(it) }
        val pair = Bitmap.createBitmap(600,330,Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(pair)
        val crop = Bitmap.createBitmap(raw,86,0,300,330)
        canvas.drawBitmap(crop,0f,0f,null)
        canvas.drawBitmap(crop,300f,0f,android.graphics.Paint().apply {
            colorFilter=android.graphics.LightingColorFilter(Color.rgb(140,140,140),0)
        })
        val faces = Portraits().use { it.locate(pair) }.sortedBy { it.box[0] }
        assertEquals(2,faces.size)
        assertTrue("Less light should get more fill",faces[1].detail[2]>faces[0].detail[2])
        val combined = printer.develop(pair,faces,false,.51f,320)
        for (face in faces) {
            val isolated = printer.develop(pair,listOf(face),false,.51f,320)
            val x = (face.box[0]*pair.width).toInt()
            val y = (face.box[1]*pair.height).toInt()
            for (dy in -18..18 step 3) for (dx in -24..24 step 3) {
                assertEquals("Second face altered its neighbour",isolated.getPixel(x+dx,y+dy),combined.getPixel(x+dx,y+dy))
            }
            isolated.recycle()
        }
        combined.recycle()
    }

    // A cold start may restore yesterday's thumbnail while a new capture is developing.
    // Match this exact output before checking or cleaning up the file.
    private fun awaitShot(store: PhotoStore, stamp: String): Saved {
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        return kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeout(15000) {
            store.recent.first { candidate ->
                candidate != null && resolver.query(candidate.uri,arrayOf("_display_name"),null,null,null)?.use {
                    it.moveToFirst() && it.getString(0)=="HIKARI_$stamp.jpg"
                } == true
            }!!
        } }
    }

    @Test fun recoverInterruptedShot() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val ctx=runner.targetContext
        val raw = runner.context.assets.open("astronaut.png").use { android.graphics.BitmapFactory.decodeStream(it) }
        val stamp = System.currentTimeMillis()
        val job = java.io.File(ctx.filesDir,"queue/${stamp}_1_0.jpg")
        job.parentFile!!.mkdirs()
        job.outputStream().use { assertTrue(raw.compress(Bitmap.CompressFormat.JPEG,95,it)) }
        lateinit var store:PhotoStore
        runner.runOnMainSync { store=PhotoStore.get(ctx); store.retry() }
        val shot=awaitShot(store,stamp.toString())
        val resolver=ctx.contentResolver
        resolver.query(shot.uri,arrayOf("_display_name"),null,null,null)!!.use {
            assertTrue(it.moveToFirst())
            assertEquals("HIKARI_$stamp.jpg",it.getString(0))
        }
        try {
            val photo=store.decode(shot.uri,1024)
            assertEquals(FilmStock.DAILY,shot.stock)
            assertEquals(512,photo.width)
            assertEquals(512,photo.height)
            assertFalse(job.exists())
        } finally { resolver.delete(shot.uri,null,null) }
    }

    @Test fun recoveryUsesTheQueuedStockForTheActualPixels() {
        val runner=InstrumentationRegistry.getInstrumentation()
        val ctx=runner.targetContext
        lateinit var store: PhotoStore
        runner.runOnMainSync { store=PhotoStore.get(ctx) }
        val temp=store.newShot(front=false,retouch=false,stock=FilmStock.C200,grainEnabled=false)
        val stamp=temp.name.substringBefore('_')
        val sky=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(67,134,231)) }
        temp.outputStream().use { assertTrue(sky.compress(Bitmap.CompressFormat.JPEG,98,it)) }
        val source=android.graphics.BitmapFactory.decodeFile(temp.absolutePath)
        val job=java.io.File(temp.parentFile,temp.nameWithoutExtension+".jpg")
        assertTrue(temp.renameTo(job))
        runner.runOnMainSync { store.retry() }
        val saved=awaitShot(store,stamp)
        try {
            assertEquals(FilmStock.C200,saved.stock)
            val output=store.decode(saved.uri,256)
            val reference=Printer(ctx,FilmStock.C200).develop(source,emptyList(),false,(stamp.toLong()%1000)/1000f,grainEnabled=false)
            val flat=(12..238).map { Color.green(output.getPixel(it,125)) }
            assertTrue("Recovery unexpectedly added grain",flat.max()-flat.min()<=1)
            val pixels=(10..245 step 4).flatMap { y->(10..245 step 4).map { x->
                abs(Color.red(output.getPixel(x,y))-Color.red(reference.getPixel(x,y)))
            } }
            assertTrue("Recovered frame did not use the C200 print",pixels.average()<2.0)
        } finally { ctx.contentResolver.delete(saved.uri,null,null) }
    }

    @Test fun albumListsOnlyPublishedPrintsInShutterOrder() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val resolver=ctx.contentResolver
        val library=PhotoLibrary(ctx)
        val stamp=System.currentTimeMillis()-86400000L
        val rows=mutableListOf<android.net.Uri>()
        val image=Bitmap.createBitmap(96,128,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        fun insert(name:String,pending:Boolean=false):android.net.Uri {
            val uri=checkNotNull(resolver.insert(Media.EXTERNAL_CONTENT_URI,ContentValues().apply {
                put(Media.DISPLAY_NAME,name)
                put(Media.MIME_TYPE,"image/jpeg")
                put(Media.RELATIVE_PATH,"DCIM/Hikari")
                put(Media.IS_PENDING,1)
            }))
            rows.add(uri)
            resolver.openOutputStream(uri)!!.use { assertTrue(image.compress(Bitmap.CompressFormat.JPEG,95,it)) }
            if (!pending) resolver.update(uri,ContentValues().apply { put(Media.IS_PENDING,0) },null,null)
            return uri
        }
        try {
            val newer=insert("HIKARI_${stamp+1}.jpg")
            insert("HIKARI_${stamp}_INPUT.jpg")
            insert("HIKARI_${stamp+2}.jpg",pending=true)
            insert("HIKARI_${stamp}_PROOF.jpg")
            val older=insert("HIKARI_$stamp.jpg")
            val pictures=library.list().filter { it.uri in rows }
            assertEquals(listOf(AlbumPhoto(newer,stamp+1),AlbumPhoto(older,stamp)),pictures)
            assertTrue(library.thumbnail(older).width>0)
            assertNull(library.details(pictures.last()).stock)
            resolver.delete(newer,null,null)
            rows.remove(newer)
            assertEquals(listOf(older),library.list().map { it.uri }.filter { it in rows })
        } finally { rows.forEach { resolver.delete(it,null,null) } }
    }

    @Test fun legacyPairJobPublishesOnlyOnePrintAndKeepsItsLabels() {
        val runner=InstrumentationRegistry.getInstrumentation()
        val ctx=runner.targetContext
        lateinit var store:PhotoStore
        runner.runOnMainSync { store=PhotoStore.get(ctx) }
        val temp=store.newShot(front=true,retouch=false,stock=FilmStock.ULTRAMAX,grainEnabled=false)
        val oldJob=java.io.File(temp.parentFile,temp.nameWithoutExtension+"_pair.tmp")
        val stamp=temp.name.substringBefore('_')
        val raw=Bitmap.createBitmap(160,120,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) }
        oldJob.outputStream().use { assertTrue(raw.compress(Bitmap.CompressFormat.JPEG,94,it)) }
        runner.runOnMainSync { store.finish(oldJob,"1×") }
        val shot=awaitShot(store,stamp)
        val resolver=ctx.contentResolver
        try {
            val library=PhotoLibrary(ctx)
            val photo=library.list().single { it.uri==shot.uri }
            assertEquals(PhotoInfo(FilmStock.ULTRAMAX,"1×"),library.details(photo))
            resolver.query(Media.EXTERNAL_CONTENT_URI,arrayOf(Media.DISPLAY_NAME),
                "${Media.DISPLAY_NAME} LIKE ?", arrayOf("HIKARI_$stamp%"),null)!!.use {
                assertEquals(1,it.count)
                assertTrue(it.moveToFirst())
                assertEquals("HIKARI_$stamp.jpg",it.getString(0))
            }
        } finally { resolver.delete(shot.uri,null,null) }
    }

    @Test fun tilesPreserveOrientationAndHalation() {
        val original = Bitmap.createBitmap(511,391,Bitmap.Config.ARGB_8888)
        for (y in 0 until 391) for (x in 0 until 511) {
            original.setPixel(x,y,when {
                x in 127..131 -> Color.WHITE
                y<180 -> Color.RED
                else -> Color.BLUE
            })
        }
        val reference = printer.develop(original,emptyList(),false,0f,512)
        val tiled = printer.develop(original,emptyList(),true,0f,128)
        assertTrue(Color.red(reference.getPixel(1,1))>200)
        assertTrue(Color.blue(reference.getPixel(1,390))>200)
        var maximum = 0
        for (y in 0 until 391) for (x in 0 until 511) {
            val a = reference.getPixel(x,y)
            val b = tiled.getPixel(510-x,y)
            for (shift in 0..16 step 8) maximum = maxOf(maximum,abs((a shr shift and 255)-(b shr shift and 255)))
        }
        assertTrue("Max difference $maximum",maximum<=4)
    }
    @Test fun faceLightIsLocalAndNeutralRampIsOrdered() {
        val image = Bitmap.createBitmap(400,200,Bitmap.Config.ARGB_8888)
        for (x in 0 until 400) for (y in 0 until 200) {
            val c = (x/20)*13
            image.setPixel(x,y,Color.rgb(c,c,c))
        }
        val face = Portrait(floatArrayOf(.5f,.5f,.15f,.4f),FloatArray(4),floatArrayOf(0f,.4f,.075f,0f))
        val base = printer.develop(image,emptyList(),false,0f)
        val lit = printer.develop(image,listOf(face),false,0f)
        assertEquals(base.getPixel(50,100),lit.getPixel(50,100))
        assertTrue(Color.red(lit.getPixel(200,100))>Color.red(base.getPixel(200,100))+8)
        val values = (10 until 400 step 20).map { Color.green(base.getPixel(it,100)) }
        assertTrue(values.zipWithNext().all { (a,b) -> a<b })
    }
}
