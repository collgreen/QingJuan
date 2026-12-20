package studio.hikari.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore.Images.Media
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.sqrt

internal data class Saved(val uri: Uri, val thumbnail: Bitmap, val caption:String?=null, val stock:FilmStock?=null)

/** Jobs survive Activity recreation. Only complete JPEGs become recoverable jobs. */
internal class PhotoStore private constructor(private val context: android.app.Application) {
    companion object {
        @Volatile private var instance: PhotoStore? = null
        fun get(ctx:Context) = instance ?: synchronized(this) {
            instance ?: PhotoStore(ctx.applicationContext as android.app.Application).also { instance=it }
        }
    }
    val library = PhotoLibrary(context)
    private val resolver = context.contentResolver
    private val album = Media.EXTERNAL_CONTENT_URI
    private val queue = File(context.filesDir,"queue").apply { mkdirs() }
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val detector = Portraits()
    val recent = MutableStateFlow<Saved?>(null)
    val processing = MutableStateFlow(0)
    val error = MutableStateFlow<String?>(null)
    init {
        scope.launch { retry() }
    }
    suspend fun refreshCover() {
        // A capture that finishes while querying must win over an older cover.
        val previous=recent.value
        val cover=withContext(Dispatchers.IO) {
            try {
                val item=library.list(firstOnly=true).firstOrNull() ?: return@withContext null
                if (previous?.uri==item.uri) previous else {
                    val info=library.details(item)
                    preview(item.uri,info.caption,info.stock)
                }
            } catch (e: CancellationException) { throw e }
            catch (_:Exception) { return@withContext previous }
        }
        recent.compareAndSet(previous,cover)
    }
    @android.annotation.SuppressLint("UsableSpace") // No cache eviction or blocking storage allocation on the shutter thread.
    fun newShot(front:Boolean, retouch:Boolean, stock:FilmStock=FilmStock.DAILY, grainEnabled:Boolean=true):File {
        check(queue.usableSpace>48L*1024*1024) { "存储空间不足" }
        val suffix=if (grainEnabled) "" else "_clean"
        return File(queue,"${System.currentTimeMillis()}_${if(front) 1 else 0}_${if(retouch) 1 else 0}_${stock.id}$suffix.tmp")
    }
    fun finish(temp:File, caption:String?=null) {
        val job = File(queue,temp.nameWithoutExtension+".jpg")
        if (temp.renameTo(job)) schedule(job,caption) else error.value="照片暂存失败，请检查存储空间"
    }
    fun retry() {
        if (processing.value>0) return
        error.value=null
        queue.listFiles()?.filter { it.extension=="jpg" }?.sortedBy { it.name }?.forEach { schedule(it) }
    }
    private fun schedule(job:File,caption:String?=null) {
        processing.value++
        scope.launch {
            try {
                recent.value = withContext(worker) {
                    // Legacy filenames have no stock or only a trailing "pair".
                    val stock=FilmStock.fromId(job.nameWithoutExtension.split('_').getOrNull(3))
                    val uri = publish(job,stock)
                    library.record(job.name.substringBefore('_'),stock,caption)
                    job.delete()
                    preview(uri,caption,stock)
                }
            } catch (e: Exception) {
                Log.e("PhotoStore","Develop failed",e)
                error.value=if(job.exists()) "照片已暂存，点此重试" else "照片已保存，请在相册查看"
            } finally { processing.value-- }
        }
    }
    private fun preview(uri: Uri,caption:String?,stock:FilmStock?) = Saved(uri,decode(uri,256),caption,stock)
    fun decode(uri:Uri, edge:Int):Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri)) { d,info,_ ->
        val ratio = maxOf(info.size.width,info.size.height).toFloat()/edge
        if(ratio>1f) d.setTargetSize((info.size.width/ratio).toInt().coerceAtLeast(1),(info.size.height/ratio).toInt().coerceAtLeast(1))
        d.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
    }
    private fun publish(job:File,stock:FilmStock):Uri {
        val parts = job.nameWithoutExtension.split('_')
        val (stamp,mirror,beauty) = parts
        val grainEnabled = "clean" !in parts
        val original = ImageDecoder.decodeBitmap(ImageDecoder.createSource(job)) { d,info,_ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            // Two full RGBA frames plus tile, camera and inference buffers share the heap.
            val pixels = minOf(12_600_000.0,Runtime.getRuntime().maxMemory()/20.0)
            val k = sqrt(pixels/(info.size.width.toDouble()*info.size.height))
            if(k<1) d.setTargetSize((info.size.width*k).toInt(),(info.size.height*k).toInt())
        }
        val result = try {
            val faces = if (beauty=="1") detector.locate(original) else emptyList()
            Printer(context,stock).develop(original,faces,mirror=="1",(stamp.toLong()%1000)/1000f,grainEnabled=grainEnabled)
        } finally { original.recycle() }
        try {
            return writePhoto("HIKARI_$stamp.jpg",stamp) { output ->
                check(result.compress(Bitmap.CompressFormat.JPEG,98,output))
            }
        } finally { result.recycle() }
    }

    private fun writePhoto(name:String,stamp:String,write:(java.io.OutputStream)->Unit):Uri {
        // Reuse a pending row on process restart. A published row is already complete.
        var pending:Uri? = null
        resolver.query(album,arrayOf(Media._ID,Media.IS_PENDING),"${Media.DISPLAY_NAME}=? AND ${Media.OWNER_PACKAGE_NAME}=?",
            arrayOf(name,context.packageName),null)?.use {
            if(it.moveToFirst()) {
                val uri = Uri.withAppendedPath(album,it.getLong(0).toString())
                if(it.getInt(1)==0) return uri
                pending=uri
            }
        }
        val data = ContentValues().apply {
            put(Media.DISPLAY_NAME,name)
            put(Media.MIME_TYPE,"image/jpeg")
            put(Media.RELATIVE_PATH,"DCIM/Hikari")
            put(Media.DATE_TAKEN,stamp.toLong())
            put(Media.IS_PENDING,1)
        }
        val uri = pending ?: checkNotNull(resolver.insert(album,data))
        try {
            checkNotNull(resolver.openOutputStream(uri,"wt")).use(write)
            check(resolver.update(uri,ContentValues().apply { put(Media.IS_PENDING,0) },null,null)==1)
            return uri
        } catch (e:Exception) {
            resolver.delete(uri,null,null)
            throw e
        }
    }
}
