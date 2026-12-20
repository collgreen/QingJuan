package studio.hikari.camera

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30.*
import android.opengl.GLUtils
import java.nio.ByteBuffer

/** One instance per EGL context. Both the viewfinder and the print use the same program. */
internal class FilmGl(
    private val read: (String) -> ByteArray,
    tables: List<Pair<String,Int>>,
    stock: FilmStock = FilmStock.DAILY
) {
    constructor(context: Context, stock: FilmStock = FilmStock.DAILY) : this(
        { name -> context.assets.open(name).use { it.readBytes() } },
        listOf("negative" to 33, "paper" to 65), stock
    )
    private val program = glCreateProgram()
    private val textures = IntArray(tables.size+2)
    private val paperUnit = tables.indexOfFirst { it.first == "paper" } + 1
    private val prints = LinkedHashMap<FilmStock,Int>(4,.75f,true)
    private var selected = stock
    private val locations = mutableMapOf<String,Int>()
    private fun location(name:String) = locations.getOrPut(name) { glGetUniformLocation(program, name) }
    private fun attach(kind:Int, source:String) {
        val shader = glCreateShader(kind)
        glShaderSource(shader,source)
        glCompileShader(shader)
        val status = IntArray(1)
        glGetShaderiv(shader,GL_COMPILE_STATUS,status,0)
        check(status[0]!=0) { glGetShaderInfoLog(shader) }
        glAttachShader(program,shader)
        glDeleteShader(shader)
    }
    init {
        attach(GL_VERTEX_SHADER,"""#version 300 es
            out vec2 uv;
            void main() {
                uv=vec2((gl_VertexID<<1)&2,gl_VertexID&2);
                gl_Position=vec4(2.*uv-1.,0.,1.);
            }""")
        attach(GL_FRAGMENT_SHADER, read("print.frag").decodeToString())
        glLinkProgram(program)
        val status = IntArray(1)
        glGetProgramiv(program,GL_LINK_STATUS,status,0)
        check(status[0]!=0) { glGetProgramInfoLog(program) }
        glUseProgram(program)
        glGenTextures(textures.size,textures,0)
        glActiveTexture(GL_TEXTURE0)
        bindTexture(GL_TEXTURE_2D,textures[0])
        glUniform1i(location("photo"),0)
        tables.forEachIndexed { i, (name, side) ->
            val asset = if (name=="paper") stock.printAsset else "$name.rgb"
            loadCube(read(asset),name,i+1,side,textures[i+1])
        }
        if (paperUnit>0) prints[stock] = textures[paperUnit]
        if (location("grains")>=0) {
            val unit = textures.lastIndex
            val field = read("grain.rgba")
            check(field.size==256*256*4) { "Invalid emulsion field" }
            val data = ByteBuffer.allocateDirect(field.size).put(field).apply { rewind() }
            glActiveTexture(GL_TEXTURE0+unit)
            bindTexture(GL_TEXTURE_2D,textures[unit])
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_REPEAT)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_REPEAT)
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,256,256,0,GL_RGBA,GL_UNSIGNED_BYTE,data)
            glUniform1i(location("grains"),unit)
            check(glGetError()==GL_NO_ERROR) { "Could not load emulsion field" }
        }
        glActiveTexture(GL_TEXTURE0)
    }

    private fun bindTexture(target:Int,texture:Int) {
        glBindTexture(target,texture)
        glTexParameteri(target,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
        glTexParameteri(target,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
        glTexParameteri(target,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
        glTexParameteri(target,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
        if (target==GL_TEXTURE_3D) glTexParameteri(target,GL_TEXTURE_WRAP_R,GL_CLAMP_TO_EDGE)
    }

    private fun loadCube(lut:ByteArray,name:String,index:Int,side:Int,texture:Int) {
        glActiveTexture(GL_TEXTURE0+index)
        bindTexture(GL_TEXTURE_3D,texture)
        check(lut.size==side*side*side*8) { "Invalid $name table" }
        val buffer = ByteBuffer.allocateDirect(lut.size).put(lut).apply { rewind() }
        glTexImage3D(GL_TEXTURE_3D,0,GL_RGBA16F,side,side,side,0,GL_RGBA,GL_HALF_FLOAT,buffer)
        glUniform1i(location(name),index)
        check(glGetError()==GL_NO_ERROR) { "Could not load $name" }
    }

    // Only the preview switches in place. A still context loads just the print
    // captured at shutter time. Texture ownership ends with the EGL context.
    fun select(stock: FilmStock) {
        if (stock==selected) return
        check(paperUnit>0)
        glUseProgram(program)
        glActiveTexture(GL_TEXTURE0+paperUnit)
        try {
            // Bound preview memory to three 65³ textures, reusing the oldest
            // GL name on a miss. Captures only ever allocate one print.
            val texture = prints.getOrPut(stock) {
                val id = if (prints.size>=3) prints.remove(prints.keys.first())!!
                         else IntArray(1).also { glGenTextures(1,it,0) }[0]
                loadCube(read(stock.printAsset),"paper",paperUnit,65,id)
                id
            }
            glBindTexture(GL_TEXTURE_3D,texture)
            selected=stock
        } finally { glActiveTexture(GL_TEXTURE0) }
    }

    fun draw(bitmap:Bitmap, faces:List<Portrait>, view:FloatArray, seed:Float,
             left:Int=0, top:Int=0, width:Int=bitmap.width, height:Int=bitmap.height,
             grainEnabled:Boolean=true) {
        glUseProgram(program)
        glUniform2f(location("stockResponse"),if (grainEnabled) selected.grain else 0f,selected.halation)
        GLUtils.texImage2D(GL_TEXTURE_2D,0,bitmap,0)
        glUniform2f(location("sizePx"),bitmap.width.toFloat(),bitmap.height.toFloat())
        glUniform2f(location("whole"),width.toFloat(),height.toFloat())
        glUniform2f(location("origin"),left.toFloat(),top.toFloat())
        glUniform4fv(location("viewRect"),1,view,0)
        glUniform1f(location("seed"),seed)
        glUniform1i(location("count"),faces.size)
        faces.forEachIndexed { i,f ->
            glUniform4fv(location("boxes[$i]"),1,f.box,0)
            glUniform4fv(location("eyes[$i]"),1,f.eyes,0)
            glUniform4fv(location("details[$i]"),1,f.detail,0)
            glUniform4fv(location("lights[$i]"),1,f.light,0)
        }
        glDrawArrays(GL_TRIANGLES,0,3)
        val error = glGetError()
        check(error==GL_NO_ERROR) { "GL error $error" }
    }
}
