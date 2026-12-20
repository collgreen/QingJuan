package studio.hikari.camera

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

private const val REPO="collgreen/QingJuan"
// The latest endpoint excludes trial releases. Both stable and trial builds use vX.Y.Z.
private const val RELEASES="https://api.github.com/repos/$REPO/releases?per_page=10"
private val routes=listOf("https://gh-proxy.org/", "https://gh-proxy.com/", "")
private val tag=Regex("""v(0|[1-9][0-9]{0,5})\.(0|[1-9][0-9]{0,5})\.(0|[1-9][0-9]{0,5})""")
private val checksum=Regex("sha256:[0-9a-f]{64}")

internal data class AppRelease(val version:String,val size:Long,val sha256:String) {
    val url get()="https://github.com/$REPO/releases/download/v$version/QingJuan-$version.apk"
}

internal fun newer(version:String,current:String=BuildConfig.VERSION_NAME):Boolean {
    if (!tag.matches("v$version") || !tag.matches("v$current")) return false
    for ((a,b) in version.split('.').zip(current.split('.'))) {
        if (a!=b) return a.toInt()>b.toInt()
    }
    return false
}

internal fun latestRelease(json:String):AppRelease {
    var best:AppRelease?=null
    val releases=JSONArray(json)
    for (i in 0 until releases.length()) {
        val item=releases.optJSONObject(i) ?: continue
        val name=item.optString("tag_name")
        if (item.optBoolean("draft",true) || !tag.matches(name)) continue
        val version=name.drop(1)
        val assets=item.optJSONArray("assets") ?: continue
        for (j in 0 until assets.length()) {
            val asset=assets.optJSONObject(j) ?: continue
            if (asset.optString("name")!="QingJuan-$version.apk" || asset.optString("state")!="uploaded") continue
            val digest=asset.optString("digest")
            val size=asset.optLong("size")
            if (size !in 1L..200L*1024*1024 || !checksum.matches(digest)) continue
            val entry=AppRelease(version,size,digest.substringAfter(':'))
            // Never let relay-provided text choose the host, path or filename.
            if (asset.optString("browser_download_url")!=entry.url) continue
            if (best==null || newer(version,best.version)) best=entry
        }
    }
    return best ?: throw IOException("No published APK")
}

internal class InvalidUpdate:IOException()
internal class InsufficientSpace:IOException()

internal object AppUpdates {
    private val downloads=Mutex()

    private suspend fun <T> fetch(url:String,read:suspend (InputStream)->T):T {
        var failure:Exception?=null
        for (prefix in routes) {
            currentCoroutineContext().ensureActive()
            try {
                var target=URL(prefix+url)
                repeat(5) {
                    currentCoroutineContext().ensureActive()
                    val host=target.host.lowercase()
                    if (target.protocol!="https" || target.userInfo!=null || target.port !in listOf(-1,443) ||
                        (host !in listOf("github.com","api.github.com","gh-proxy.org","gh-proxy.com") &&
                         !host.endsWith(".githubusercontent.com"))) throw IOException("Unexpected redirect")
                    val conn=target.openConnection() as HttpsURLConnection
                    try {
                        conn.instanceFollowRedirects=false
                        conn.connectTimeout=5000
                        conn.readTimeout=if (url==RELEASES) 6000 else 15000
                        conn.useCaches=false
                        conn.setRequestProperty("User-Agent","QingJuan/Android")
                        conn.setRequestProperty("Accept-Encoding","identity")
                        when (conn.responseCode) {
                            200 -> return conn.inputStream.buffered(65536).use { read(it) }
                            301,302,303,307,308 -> target=URL(target,conn.getHeaderField("Location") ?: throw IOException())
                            else -> throw IOException("HTTP ${conn.responseCode}")
                        }
                    } finally { conn.disconnect() }
                }
                throw IOException("Too many redirects")
            } catch (e:CancellationException) { throw e }
            catch (e:Exception) { if (failure !is InvalidUpdate) failure=e }
        }
        throw failure ?: IOException()
    }

    suspend fun check():AppRelease=withContext(Dispatchers.IO) {
        fetch(RELEASES) { input ->
            val bytes=ByteArrayOutputStream()
            val block=ByteArray(8192)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n=input.read(block)
                if (n<0) break
                if (bytes.size()+n>1024*1024) throw IOException("Unexpected release response")
                bytes.write(block,0,n)
            }
            latestRelease(bytes.toString("UTF-8"))
        }
    }

    internal suspend fun verifyStream(input:InputStream,output:OutputStream?,release:AppRelease,
                                     report:suspend (Int)->Unit) {
        val digest=MessageDigest.getInstance("SHA-256")
        val block=ByteArray(65536)
        var total=0L
        var percent=-1
        while (true) {
            currentCoroutineContext().ensureActive()
            val n=input.read(block)
            if (n<0) break
            total+=n
            if (total>release.size) throw InvalidUpdate()
            digest.update(block,0,n)
            output?.write(block,0,n)
            val next=(100*total/release.size).toInt()
            if (next!=percent) { percent=next; report(percent) }
        }
        val hex=digest.digest().joinToString("") { "%02x".format(it) }
        if (total!=release.size || hex!=release.sha256) throw InvalidUpdate()
    }

    // A relay can supply both a file and its digest. Authorize upgrades only
    // against the installed app's signing identity, independently of that data.
    @Suppress("DEPRECATION")
    internal fun verifyPackage(context:Context,file:File,release:AppRelease) {
        val pm=context.packageManager
        val flags=PackageManager.GET_SIGNING_CERTIFICATES
        val installed=pm.getPackageInfo(context.packageName,flags)
        val update=pm.getPackageArchiveInfo(file.absolutePath,flags) ?: throw InvalidUpdate()
        val trusted=installed.signingInfo?.apkContentsSigners?.toSet()
        if (trusted.isNullOrEmpty() || trusted!=update.signingInfo?.apkContentsSigners?.toSet() ||
            update.packageName!=installed.packageName || update.versionName!=release.version ||
            !newer(release.version) || update.longVersionCode<=installed.longVersionCode) throw InvalidUpdate()
    }

    @android.annotation.SuppressLint("UsableSpace") // Best effort only; actual write errors are handled as well.
    suspend fun download(context:Context,release:AppRelease,report:(Int)->Unit):File=withContext(Dispatchers.IO) {
        downloads.withLock {
            if (!newer(release.version)) throw InvalidUpdate()
            val directory=File(context.cacheDir,"updates").apply { mkdirs() }
            val apk=File(directory,"QingJuan-${release.version}.apk")
            directory.listFiles()?.filter { it.name.startsWith("QingJuan-") && it!=apk }?.forEach { it.delete() }
            if (apk.isFile) {
                try {
                    apk.inputStream().use { verifyStream(it,null,release) {} }
                    verifyPackage(context,apk,release)
                    return@withLock apk
                } catch (e:CancellationException) { throw e }
                catch (_:Exception) { apk.delete() }
            }
            val temp=File(directory,"pending.apk")
            if (directory.usableSpace < release.size + 64L*1024*1024) throw InsufficientSpace()
            try {
                fetch(release.url) { input ->
                    temp.outputStream().use { output ->
                        verifyStream(input,output,release) { n -> withContext(Dispatchers.Main) { report(n) } }
                    }
                }
                currentCoroutineContext().ensureActive()
                verifyPackage(context,temp,release)
                if (!temp.renameTo(apk)) throw IOException("Could not save APK")
                apk
            } finally { temp.delete() }
        }
    }
}
