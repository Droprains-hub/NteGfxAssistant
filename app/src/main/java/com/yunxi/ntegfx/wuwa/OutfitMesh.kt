package com.yunxi.ntegfx.wuwa

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.view.MotionEvent
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

internal class OutfitMesh(
    val positions: ByteBuffer, val uv: ByteBuffer, val indices: ByteBuffer,
    val vertices: Int, val frames: Int, val origin: FloatArray, val scale: Float,
    val partCount: Int,
) {
    val triangles get() = indices.capacity() / 12

    companion object {
        private fun buffer(n: Int) = ByteBuffer.allocateDirect(n).order(ByteOrder.LITTLE_ENDIAN)

        fun read(file: File): OutfitMesh {
            val m = WwmiMeshReader.Mesh().apply { load(file) }
            val points = m.buf[1].asFloatBuffer()
            val lo = FloatArray(3) { Float.POSITIVE_INFINITY }
            val hi = FloatArray(3) { Float.NEGATIVE_INFINITY }
            val uv = buffer(m.count * 8)
            repeat(m.count) { i ->
                for (j in 0..2) {
                    val v = points.get(i * 3 + j)
                    lo[j] = minOf(lo[j], v)
                    hi[j] = maxOf(hi[j], v)
                }
                for (j in 0..1) uv.putFloat(WwmiMeshReader.half(m.buf[5].getShort(i * 16 + j * 2)))
            }
            val size = (0..2).maxOf { hi[it] - lo[it] }
            require(size > .00001f)
            return OutfitMesh(m.buf[1], uv, m.buf[0], m.count, 1,
                FloatArray(3) { (hi[it] + lo[it]) * .5f }, 1.65f / size, m.draws.size)
        }
    }
}

internal data class OutfitView(
    val zUp: Boolean = false,
    val image: Bitmap? = null, val reset: Int = 0,
)

internal class OutfitSurface(context: Context, mesh: OutfitMesh, failed: () -> Unit) : GLSurfaceView(context) {
    private val painter = OutfitRenderer(mesh) { post { failed() } }
    private var x = 0f
    private var y = 0f
    private var span = 0f
    private var reset = 0

    init {
        setEGLContextClientVersion(3)
        setRenderer(painter)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun bind(view: OutfitView) {
        if (view.reset != reset) {
            reset = view.reset
            painter.yaw = -.25f
            painter.pitch = .08f
            painter.zoom = 1f
        }
        painter.state = view
        requestRender()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        if (e.pointerCount == 2) {
            val distance = kotlin.math.hypot(e.getX(0)-e.getX(1), e.getY(0)-e.getY(1))
            if (e.actionMasked == MotionEvent.ACTION_MOVE && span > 0)
                painter.zoom = (painter.zoom * distance / span).coerceIn(.3f, 5f)
            span = distance
        } else {
            if (e.actionMasked == MotionEvent.ACTION_MOVE && span == 0f) {
                painter.yaw += (e.x - x) * 5f / max(1, width)
                painter.pitch = (painter.pitch + (e.y - y) * 4f / max(1, height)).coerceIn(-1.55f, 1.55f)
            }
            span = 0f
        }
        x = e.x
        y = e.y
        requestRender()
        return true
    }
}

private class OutfitRenderer(val mesh: OutfitMesh, val failed: () -> Unit) : GLSurfaceView.Renderer {
    @Volatile var state = OutfitView()
    @Volatile var yaw = -.25f
    @Volatile var pitch = .08f
    @Volatile var zoom = 1f
    private var ratio = 1f
    private var program = 0
    private val vbo = IntArray(3)
    private val textures = IntArray(1)
    private var current: Bitmap? = null

    private fun shader(kind: Int, src: String) {
        val sh = glCreateShader(kind)
        glShaderSource(sh, src)
        glCompileShader(sh)
        val ok = IntArray(1)
        glGetShaderiv(sh, GL_COMPILE_STATUS, ok, 0)
        check(ok[0] != 0) { glGetShaderInfoLog(sh) }
        glAttachShader(program, sh)
        glDeleteShader(sh)
    }

    private fun upload(slot: Int, bitmap: Bitmap) {
        glBindTexture(GL_TEXTURE_2D, textures[slot])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)
        check(glGetError() == GL_NO_ERROR)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            current = null
            program = glCreateProgram()
            shader(GL_VERTEX_SHADER, """#version 300 es
                layout(location=0) in vec3 p;
                layout(location=1) in vec2 uv;
                uniform vec3 center;
                uniform vec4 view;
                uniform bool flip;
                out vec3 point;
                out vec2 st;
                void main(){
                    vec3 a=p-center;
                    if(flip) a=vec3(a.x,a.z,-a.y);
                    float c=cos(view.x),s=sin(view.x),b=cos(view.y),d=sin(view.y);
                    vec3 v=vec3(c*a.x+s*a.z,a.y,c*a.z-s*a.x);
                    point=vec3(v.x,b*v.y-d*v.z,d*v.y+b*v.z)*view.z;
                    st=uv;
                    gl_Position=vec4(point.x/view.w,point.y,-point.z*.1,1.);
                }""")
            shader(GL_FRAGMENT_SHADER, """#version 300 es
                precision highp float;
                in vec3 point;
                in vec2 st;
                uniform sampler2D atlas;
                uniform bool textured;
                out vec4 color;
                void main(){
                    vec3 n=normalize(cross(dFdx(point),dFdy(point)));
                    if(n.z<0.) n=-n;
                    vec3 t=textured?texture(atlas,st).rgb:vec3(.51,.77,.83);
                    float diffuse=max(dot(n,normalize(vec3(-.48,.86,.58))),0.);
                    float edge=pow(1.-clamp(n.z,0.,1.),3.);
                    vec3 col=t*(.73+.39*diffuse)+vec3(.05,.09,.13)*edge;
                    color=vec4(col,1.);
                }""")
            glLinkProgram(program)
            val ok = IntArray(1)
            glGetProgramiv(program, GL_LINK_STATUS, ok, 0)
            check(ok[0] != 0)
            glUseProgram(program)
            glEnable(GL_DEPTH_TEST)
            glClearColor(.075f, .122f, .18f, 1f)
            glGenBuffers(3, vbo, 0)
            listOf(mesh.positions, mesh.uv, mesh.indices).forEachIndexed { i, data ->
                if (data.capacity() == 0) return@forEachIndexed
                val kind = if (i == 2) GL_ELEMENT_ARRAY_BUFFER else GL_ARRAY_BUFFER
                glBindBuffer(kind, vbo[i])
                glBufferData(kind, data.capacity(), data.duplicate().apply { rewind() }, GL_STATIC_DRAW)
                check(glGetError() == GL_NO_ERROR)
            }
            glEnableVertexAttribArray(1)
            glEnableVertexAttribArray(0)
            glBindBuffer(GL_ARRAY_BUFFER, vbo[1])
            glVertexAttribPointer(1, 2, GL_FLOAT, false, 0, 0)
            glGenTextures(1, textures, 0)
        } catch (_: Exception) {
            program = 0
            failed()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        glViewport(0,0,w,h)
        ratio = w.toFloat() / max(1,h)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (program == 0) return
        val s = state
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        if (s.image != null && current !== s.image) {
            try { upload(0, s.image); current = s.image } catch (_: Exception) {
                program = 0
                failed()
                return
            }
        }
        fun id(name: String) = glGetUniformLocation(program, name)
        glUniform3fv(id("center"), 1, mesh.origin, 0)
        glUniform4f(id("view"), yaw, pitch, mesh.scale * zoom * minOf(1f,ratio*1.2f), ratio)
        glUniform1i(id("flip"), if (s.zUp) 1 else 0)
        glBindBuffer(GL_ARRAY_BUFFER, vbo[0])
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0)
        glUniform1i(id("textured"), if (s.image != null) 1 else 0)
        glBindTexture(GL_TEXTURE_2D, textures[0])
        glDrawElements(GL_TRIANGLES, mesh.indices.capacity() / 4, GL_UNSIGNED_INT, 0)
    }
}
