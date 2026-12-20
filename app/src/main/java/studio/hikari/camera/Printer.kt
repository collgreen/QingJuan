package studio.hikari.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES30.*
import java.nio.ByteBuffer
import kotlin.math.ceil

internal class Printer(private val createFilm: () -> FilmGl, private val radius: Double = 5.5) {
    constructor(context: Context, stock: FilmStock = FilmStock.DAILY) : this({ FilmGl(context,stock) })
    // Keep GPU memory independent of sensor resolution. Render an overlapping margin
    // for every tile so filtering can cross its boundary without edge replication.
    fun develop(source: Bitmap, faces: List<Portrait>, mirror:Boolean, seed:Float, side:Int=1024, grainEnabled:Boolean=true):Bitmap = offscreen(side,side) {
        val film = createFilm()
        val width = source.width
        val height = source.height
        val result = Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        if (mirror) canvas.scale(-1f,1f,width/2f,height/2f)
        val block = Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888)
        val data = ByteBuffer.allocateDirect(side*side*4)
        // Furthest tap is 5.5 units along either axis, plus bilinear support.
        val pad = ceil(radius*maxOf(1f,minOf(width,height)/850f)).toInt()+2
        for (y in 0 until height step side) for (x in 0 until width step side) {
            val x0 = maxOf(0,x-pad)
            val y0 = maxOf(0,y-pad)
            val w = minOf(side,width-x)
            val h = minOf(side,height-y)
            val tile = Bitmap.createBitmap(source,x0,y0,minOf(width,x+w+pad)-x0,minOf(height,y+h+pad)-y0)
            val tw = tile.width.toFloat()
            val th = tile.height.toFloat()
            glViewport(0,0,w,h)
            // Face lighting is evaluated only at the centre pixel, before
            // sampling the original photo for diffusion. Skip entire empty tiles.
            val visible = if (faces.isEmpty()) faces else faces.filter { face ->
                val b = face.box
                // Include the full jaw taper (1.20 / 0.84 radii) and leave a margin.
                (b[0]+1.25f*b[2])*width >= x && (b[0]-1.25f*b[2])*width <= x+w &&
                    (b[1]+1.5f*b[3])*height >= y && (b[1]-1.25f*b[3])*height <= y+h
            }
            film.draw(tile,visible,floatArrayOf((x-x0)/tw,(y-y0)/th,w/tw,h/th),seed,x0,y0,width,height,grainEnabled)
            if (tile !== source) tile.recycle()
            data.rewind()
            glPixelStorei(GL_PACK_ROW_LENGTH,side)
            glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,data)
            check(glGetError()==GL_NO_ERROR)
            data.rewind()
            block.copyPixelsFromBuffer(data)
            canvas.drawBitmap(block,Rect(0,0,w,h),Rect(x,y,x+w,y+h),null)
        }
        block.recycle()
        result
    }
}

internal fun <T> offscreen(width:Int, height:Int, render:() -> T): T {
    val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
    check(eglInitialize(display,null,0,null,0))
    var surface = EGL_NO_SURFACE
    var egl = EGL_NO_CONTEXT
    try {
        val attrs = intArrayOf(EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,
            EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,0x40,EGL_NONE)
        val configs = arrayOfNulls<EGLConfig>(1)
        check(eglChooseConfig(display,attrs,0,configs,0,1,IntArray(1),0) && configs[0]!=null)
        egl = eglCreateContext(display,configs[0],EGL_NO_CONTEXT,intArrayOf(EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE),0)
        surface = eglCreatePbufferSurface(display,configs[0],intArrayOf(EGL_WIDTH,width,EGL_HEIGHT,height,EGL_NONE),0)
        check(eglMakeCurrent(display,surface,surface,egl))
        return render()
    } finally {
        eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT)
        if (surface!=EGL_NO_SURFACE) eglDestroySurface(display,surface)
        if (egl!=EGL_NO_CONTEXT) eglDestroyContext(display,egl)
        eglTerminate(display)
        eglReleaseThread()
    }
}
