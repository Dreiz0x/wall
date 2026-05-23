package com.galancore.livewallpaper

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.min

/**
 * TouchRipple
 *
 * Genera un ripple oscuro-verde sutil donde el usuario tocó.
 * Se dibuja como un quad fullscreen con un shader que evalúa la onda
 * radial en el fragmento.
 *
 * Soporta hasta 4 ripples simultáneos para no acumular dibujos.
 */
class TouchRipple(private val aspect: Float) {

    data class Ripple(var x: Float, var y: Float, var startT: Float, var alive: Boolean = true)

    private val ripples = Array(4) { Ripple(0f, 0f, -10f, false) }
    private var ringIdx = 0

    private var program: ShaderProgram? = null
    private lateinit var quadBuf: FloatBuffer

    private val data = FloatArray(4 * 3) // x,y,startT por ripple

    fun setupGL() {
        program = ShaderProgram(VERT, FRAG)
        // Quad NDC fullscreen
        val verts = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f
        )
        quadBuf = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(verts); position(0) }
    }

    fun release() { program?.release(); program = null }

    fun spawn(ndcX: Float, ndcY: Float, tNow: Float) {
        ripples[ringIdx].x = ndcX
        ripples[ringIdx].y = ndcY
        ripples[ringIdx].startT = tNow
        ripples[ringIdx].alive = true
        ringIdx = (ringIdx + 1) % ripples.size
    }

    /**
     * Dibuja todos los ripples activos (vida ~1.2s).
     */
    fun render(tNow: Float) {
        val p = program ?: return
        var anyAlive = false
        for (i in ripples.indices) {
            val r = ripples[i]
            val age = tNow - r.startT
            if (r.alive && age < 1.4f) {
                anyAlive = true
                data[i * 3 + 0] = r.x
                data[i * 3 + 1] = r.y
                data[i * 3 + 2] = age
            } else {
                r.alive = false
                data[i * 3 + 0] = 0f
                data[i * 3 + 1] = 0f
                data[i * 3 + 2] = 99f
            }
        }
        if (!anyAlive) return

        p.use()
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)

        val aPos = p.attrib("aPos")
        quadBuf.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quadBuf)

        GLES20.glUniform1f(p.uniform("uAspect"), aspect)
        GLES20.glUniform3fv(p.uniform("uR0"), 1, floatArrayOf(data[0], data[1], data[2]), 0)
        GLES20.glUniform3fv(p.uniform("uR1"), 1, floatArrayOf(data[3], data[4], data[5]), 0)
        GLES20.glUniform3fv(p.uniform("uR2"), 1, floatArrayOf(data[6], data[7], data[8]), 0)
        GLES20.glUniform3fv(p.uniform("uR3"), 1, floatArrayOf(data[9], data[10], data[11]), 0)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
    }

    companion object {
        private const val VERT = """
            attribute vec2 aPos;
            varying vec2 vNdc;
            void main() {
                vNdc = aPos;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """

        // Shader: evalúa hasta 4 ripples como anillos suaves que se expanden.
        // Cada ripple: centro (x,y) en NDC, age en segundos.
        // El anillo viaja a ~0.9 NDC/s y muere a 1.4s con fade exponencial.
        private const val FRAG = """
            precision mediump float;
            uniform float uAspect;
            uniform vec3 uR0;
            uniform vec3 uR1;
            uniform vec3 uR2;
            uniform vec3 uR3;
            varying vec2 vNdc;

            float ripple(vec2 center, float age) {
                if (age > 1.4 || age < 0.0) return 0.0;
                vec2 d = vec2((vNdc.x - center.x) * uAspect, vNdc.y - center.y);
                float dist = length(d);
                float radius = age * 0.85;
                // Anillo gaussiano
                float w = 0.06 + age * 0.02;
                float ring = exp(-pow((dist - radius) / w, 2.0));
                float fade = exp(-age * 2.2);
                return ring * fade;
            }

            void main() {
                float r = 0.0;
                r += ripple(uR0.xy, uR0.z);
                r += ripple(uR1.xy, uR1.z);
                r += ripple(uR2.xy, uR2.z);
                r += ripple(uR3.xy, uR3.z);
                // Color verde-blanco oscuro
                vec3 col = mix(vec3(0.04, 0.18, 0.12), vec3(0.45, 1.0, 0.78), clamp(r * 2.0, 0.0, 1.0));
                float a = clamp(r * 0.55, 0.0, 0.7);
                gl_FragColor = vec4(col * a, a);
            }
        """
    }
}
