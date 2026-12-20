package studio.hikari.camera

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.mutableStateOf
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

@android.annotation.SuppressLint("ViewConstructor") // Constructed in Compose, never inflated.
internal class Viewfinder(context: Context, private val mirror:Boolean, private val onError:()->Unit) : GLSurfaceView(context), GLSurfaceView.Renderer {
    private val spare = AtomicReference<Bitmap?>()
    private val incoming = AtomicReference<Bitmap?>()
    private val faceExecutor = Executors.newSingleThreadExecutor()
    private val portraits = Portraits()
    private val analyzing = AtomicBoolean(false)
    private var lastAttempt = 0L
    @Volatile private var preview=PreviewFaces()
    @Volatile private var active=true
    @Volatile var streaming=true
        set(value) {
            if (field && !value) resetFaces()
            field=value
        }
    @Volatile var look=FilmLook()
    val visibleLook=mutableStateOf<FilmLook?>(null)
    private var renderedLook:FilmLook?=null
    @Volatile var beauty=true
        set(value) {
            if (field && !value) resetFaces()
            field=value
        }
    // Drop in-flight results from the previous crop, session or beauty setting.
    fun resetFaces() { preview=PreviewFaces() }
    private var program:FilmGl?=null
    private var aspect=1f
    private var packedRows:java.nio.ByteBuffer?=null
    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8,8,8,8,0,0)
        setRenderer(this)
        renderMode=RENDERMODE_WHEN_DIRTY
    }
    fun offer(image: ImageProxy) {
        if(!active || !streaming) {
            return
        }
        val plane = image.planes[0]
        val buffer = plane.buffer
        val w = image.width
        val h = image.height
        val frame = spare.getAndSet(null)?.takeIf { it.width==w && it.height==h }
            ?: Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        buffer.rewind()
        if (plane.rowStride==w*4) frame.copyPixelsFromBuffer(buffer) else {
            val packed=packedRows?.takeIf { it.capacity()==w*h*4 } ?: java.nio.ByteBuffer.allocateDirect(w*h*4).also { packedRows=it }
            packed.clear()
            for(y in 0 until h) {
                buffer.limit(buffer.capacity()).position(y*plane.rowStride).limit(y*plane.rowStride+w*4)
                packed.put(buffer)
            }
            frame.copyPixelsFromBuffer(packed.rewind())
        }
        val now = SystemClock.elapsedRealtime()
        val session=preview
        if (beauty && now-lastAttempt>=200 && analyzing.compareAndSet(false,true)) {
            lastAttempt=now
            val copy=frame.copy(Bitmap.Config.ARGB_8888,false)
            faceExecutor.execute {
                try {
                    val next=portraits.locate(copy)
                    session.update(next,now,SystemClock.elapsedRealtime())
                } finally { copy.recycle(); analyzing.set(false) }
            }
        }
        incoming.getAndSet(frame)?.let { spare.set(it) }
        requestRender()
    }
    override fun onSurfaceCreated(gl:GL10?, config:EGLConfig?) {
        renderedLook=null
        try { program=FilmGl(context,look.stock) } catch(e:Exception) { fail(e) }
    }
    override fun onSurfaceChanged(gl:GL10?,w:Int,h:Int) {
        aspect=w.toFloat()/h
        glViewport(0,0,w,h)
    }
    override fun onDrawFrame(gl:GL10?) {
        val frame = incoming.getAndSet(null) ?: return
        val ratio = frame.width.toFloat()/frame.height/aspect
        val dx = minOf(1f,1f/ratio)
        val dy = minOf(1f,ratio)
        val x = if (mirror) -dx else dx
        val faces = if(beauty) preview.at(SystemClock.elapsedRealtime()) else emptyList()
        try {
            val target=look
            val film=program ?: return
            film.select(target.stock)
            film.draw(frame,faces,floatArrayOf((1-x)/2,(1+dy)/2,x,-dy),.23f,grainEnabled=target.grainEnabled)
            if (renderedLook!=target) {
                renderedLook=target
                post { if (active && look==target) visibleLook.value=target }
            }
        }
        catch (e:Exception) { fail(e) }
        finally { spare.set(frame) }
    }
    private fun fail(e:Exception) {
        Log.e("Viewfinder","GL rendering failed",e)
        active=false
        post { onError() }
    }
    fun release() {
        active=false
        faceExecutor.execute { if (lastAttempt>0) portraits.close() }
        faceExecutor.shutdown()
    }
}
