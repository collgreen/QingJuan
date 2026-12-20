package studio.hikari.camera

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore.Images.Media
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import org.json.JSONObject

internal data class AlbumPhoto(val uri:Uri, val stamp:Long)
internal data class PhotoInfo(val stock:FilmStock?=null, val caption:String?=null)

/** MediaStore owns the list of pictures. Preferences contain only local labels, never image data. */
internal class PhotoLibrary(private val context:Context) {
    private val resolver=context.contentResolver
    private val collection=Media.EXTERNAL_CONTENT_URI
    private val prefs=context.getSharedPreferences("photos",Context.MODE_PRIVATE)
    private val printName=Regex("HIKARI_([0-9]{13})\\.jpg")
    private val thumbnails=object:LruCache<Uri,Bitmap>(12*1024*1024) {
        override fun sizeOf(key:Uri,value:Bitmap)=value.allocationByteCount
    }

    // Use the shutter timestamp, even when older files finish developing later.
    fun list(firstOnly:Boolean=false):List<AlbumPhoto> = buildList {
        val selection="${Media.OWNER_PACKAGE_NAME}=? AND ${Media.IS_PENDING}=0 AND ${Media.DISPLAY_NAME} LIKE ?"
        val columns=arrayOf(Media._ID,Media.DISPLAY_NAME)
        val cursor=checkNotNull(resolver.query(collection,columns,selection,
            arrayOf(context.packageName,"HIKARI%.jpg"),"${Media.DISPLAY_NAME} DESC, ${Media._ID} DESC"))
        cursor.use {
            while (it.moveToNext()) {
                val match=printName.matchEntire(it.getString(1) ?: continue) ?: continue
                add(AlbumPhoto(ContentUris.withAppendedId(collection,it.getLong(0)),match.groupValues[1].toLong()))
                if (firstOnly) break
            }
        }
    }

    // Observe only while the album is open, including when the worker publishes
    // a new print or the system gallery moves a picture to the trash.
    fun changes()=callbackFlow {
        val observer=object:ContentObserver(null) {
            override fun onChange(selfChange:Boolean) { trySend(Unit) }
        }
        resolver.registerContentObserver(collection,true,observer)
        trySend(Unit)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.conflate()

    fun record(stamp:String,stock:FilmStock,caption:String?) {
        prefs.edit().putString("film:$stamp",stock.id).putString("lens:$stamp",caption).apply()
    }

    fun details(photo:AlbumPhoto):PhotoInfo {
        val stamp=photo.stamp
        val id=prefs.getString("film:$stamp",null)
        if (id!=null) return PhotoInfo(FilmStock.fromId(id),prefs.getString("lens:$stamp",null))
        // Before the album existed only the latest capture had a local caption.
        if (photo.uri.toString()==prefs.getString("last",null)) {
            return PhotoInfo(prefs.getString("lastFilm",null)?.let { FilmStock.fromId(it) }, prefs.getString("lensCaption",null))
        }
        // Read the old comparison print if available. Never infer a stock from
        // today's settings for a legacy photo with no record.
        return runCatching {
            val description=resolver.openInputStream(photo.uri)?.use {
                ExifInterface(it).getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)
            } ?: return PhotoInfo()
            val report=JSONObject(description)
            if (!report.optString("app").startsWith("Hikari ")) return PhotoInfo()
            val stock=FilmStock.entries.firstOrNull { it.id==report.optString("film") }
            PhotoInfo(stock,shotCaption(description,LensProfile(Build.MODEL,report.optString("side")=="front")))
        }.getOrDefault(PhotoInfo())
    }

    fun thumbnail(uri:Uri):Bitmap = thumbnails.get(uri) ?: resolver.loadThumbnail(uri,android.util.Size(384,384),null)
        .also { thumbnails.put(uri,it) }
}
