package com.galancore.livewallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * ParticleSystem
 *
 * Sistema de partículas orbitales con varias capas:
 *  - Capa 0 (cerca):  rápidas, brillantes, cerca del anillo
 *  - Capa 1 (media):  velocidad media
 *  - Capa 2 (lejos):  lentas, tenues
 *  - Capa 3 (polvo):  casi inmóviles, muy pequeñas, alpha bajo
 *
 * Renderizado con GL_POINTS + textura de chispa con falloff radial.
 * Usa SoA (Struct of Arrays) para velocidad y cero allocations por frame.
 *
 * Las partículas siguen órbitas elípticas pseudo-Keplerianas con leve
 * jitter para no parecer mecánicas.
 *
 * También gestiona pequeñas "microchispas" residuales que aparecen y
 * desaparecen cerca del anillo (vida finita, fade in/out).
 */
class ParticleSystem(
    private var count: Int,
    private val centerNdcX: Float,
    private val centerNdcY: Float,
    private val ringRadiusNdc: Float,
    private val aspect: Float, // width/height
    private val trails: Boolean
) {

    // SoA — arrays paralelos
    private var rx = FloatArray(count)
    private var ry = FloatArray(count)
    private var omega = FloatArray(count)
    private var phase = FloatArray(count)
    private var size = FloatArray(count)
    private var alpha = FloatArray(count)
    private var r = FloatArray(count)
    private var g = FloatArray(count)
    private var b = FloatArray(count)
    private var layer = IntArray(count)
    private var tilt = FloatArray(count) // ángulo de inclinación de la órbita

    // Microchispas
    private val sparkMax = 24
    private var sparkAlive = 0
    private val sparkX = FloatArray(sparkMax)
    private val sparkY = FloatArray(sparkMax)
    private val sparkVx = FloatArray(sparkMax)
    private val sparkVy = FloatArray(sparkMax)
    private val sparkLife = FloatArray(sparkMax)
    private val sparkMaxLife = FloatArray(sparkMax)

    // Disturbance (touch)
    private var disturbX = 0f
    private var disturbY = 0f
    private var disturbStrength = 0f

    // Buffers GL (reutilizados, nunca reallocated por frame)
    // Por partícula: x, y, size, alpha, r, g, b  -> 7 floats
    private var vboData: FloatBuffer
    private val stride = 7
    private var program: ShaderProgram? = null
    private var sparkTexture: Int = 0

    init {
        randomize()
        vboData = ByteBuffer.allocateDirect(count * stride * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
    }

    private fun randomize() {
        val rng = Random.Default
        for (i in 0 until count) {
            // Distribución de capa
            val layerRoll = rng.nextFloat()
            layer[i] = when {
                layerRoll < 0.18f -> 0   // cerca
                layerRoll < 0.55f -> 1   // media
                layerRoll < 0.82f -> 2   // lejos
                else -> 3                 // polvo
            }
            val baseR = when (layer[i]) {
                0 -> ringRadiusNdc * (0.95f + rng.nextFloat() * 0.25f)
                1 -> ringRadiusNdc * (1.15f + rng.nextFloat() * 0.45f)
                2 -> ringRadiusNdc * (1.55f + rng.nextFloat() * 0.85f)
                else -> ringRadiusNdc * (0.4f + rng.nextFloat() * 2.4f) // polvo en todo lado
            }
            // Eje elíptico (anillo del disco de Gargantúa: más X que Y por la perspectiva del anillo)
            val ellipse = 0.55f + rng.nextFloat() * 0.4f
            rx[i] = baseR
            ry[i] = baseR * ellipse
            // Inclinación leve del plano orbital
            tilt[i] = (rng.nextFloat() - 0.5f) * 0.35f
            // Velocidad angular: las cercanas más rápidas (Kepleriano suave)
            val v = when (layer[i]) {
                0 -> 0.55f + rng.nextFloat() * 0.4f
                1 -> 0.28f + rng.nextFloat() * 0.25f
                2 -> 0.10f + rng.nextFloat() * 0.13f
                else -> 0.02f + rng.nextFloat() * 0.05f
            }
            omega[i] = v * if (rng.nextFloat() < 0.92f) 1f else -1f // 8% retrógradas
            phase[i] = rng.nextFloat() * (Math.PI.toFloat() * 2f)

            // Tamaño
            size[i] = when (layer[i]) {
                0 -> 4.5f + rng.nextFloat() * 4.0f
                1 -> 3.0f + rng.nextFloat() * 3.0f
                2 -> 2.0f + rng.nextFloat() * 2.0f
                else -> 1.2f + rng.nextFloat() * 1.4f
            }

            // Alpha base
            alpha[i] = when (layer[i]) {
                0 -> 0.75f + rng.nextFloat() * 0.25f
                1 -> 0.45f + rng.nextFloat() * 0.3f
                2 -> 0.18f + rng.nextFloat() * 0.22f
                else -> 0.08f + rng.nextFloat() * 0.10f
            }

            // Color: paleta verde esmeralda / blanco frío / plata
            val cr = rng.nextFloat()
            when {
                cr < 0.45f -> { r[i] = 0.11f; g[i] = 0.95f; b[i] = 0.66f } // emerald
                cr < 0.75f -> { r[i] = 0.92f; g[i] = 1.00f; b[i] = 0.96f } // cold white
                cr < 0.92f -> { r[i] = 0.72f; g[i] = 0.84f; b[i] = 0.78f } // silver
                else       -> { r[i] = 0.35f; g[i] = 0.85f; b[i] = 0.55f } // emerald dim
            }
        }
    }

    fun setupGL() {
        program = ShaderProgram(VERT, FRAG)
        sparkTexture = TextureLoader.loadFromBitmap(buildSparkBitmap(), mipmap = true)
    }

    fun release() {
        program?.release(); program = null
        TextureLoader.deleteTexture(sparkTexture); sparkTexture = 0
    }

    fun applyDisturbance(ndcX: Float, ndcY: Float, strength: Float) {
        disturbX = ndcX
        disturbY = ndcY
        disturbStrength = strength.coerceAtMost(1.0f)
        // spawn 6 microchispas en la zona
        for (k in 0 until 6) {
            spawnSpark(ndcX + (Random.nextFloat() - 0.5f) * 0.05f,
                       ndcY + (Random.nextFloat() - 0.5f) * 0.05f,
                       (Random.nextFloat() - 0.5f) * 0.6f,
                       (Random.nextFloat() - 0.5f) * 0.6f)
        }
    }

    private fun spawnSpark(x: Float, y: Float, vx: Float, vy: Float) {
        // Buscar slot libre
        for (i in 0 until sparkMax) {
            if (sparkLife[i] <= 0f) {
                sparkX[i] = x; sparkY[i] = y
                sparkVx[i] = vx; sparkVy[i] = vy
                val life = 0.4f + Random.nextFloat() * 0.9f
                sparkLife[i] = life; sparkMaxLife[i] = life
                if (i >= sparkAlive) sparkAlive = i + 1
                return
            }
        }
    }

    /**
     * Avanza el sistema. dt en segundos.
     * tNow: tiempo absoluto (para fase orbital coherente).
     * profile: parámetros del usuario.
     */
    fun update(dt: Float, tNow: Float, orbitalSpeedMul: Float) {
        // Atenuar disturbance
        disturbStrength *= (1f - dt * 1.5f).coerceAtLeast(0f)

        // Microchispas: integración simple con drag y gravedad hacia el centro
        for (i in 0 until sparkAlive) {
            if (sparkLife[i] <= 0f) continue
            // pseudo-gravedad hacia el centro
            val dx = centerNdcX - sparkX[i]
            val dy = centerNdcY - sparkY[i]
            val d2 = dx * dx + dy * dy + 0.01f
            val a = 0.55f / d2
            sparkVx[i] += dx * a * dt
            sparkVy[i] += dy * a * dt
            // drag
            sparkVx[i] *= (1f - dt * 0.7f)
            sparkVy[i] *= (1f - dt * 0.7f)
            sparkX[i] += sparkVx[i] * dt
            sparkY[i] += sparkVy[i] * dt
            sparkLife[i] -= dt
        }
    }

    /**
     * Rellena el VBO con la posición actual de cada partícula.
     * Cero allocations: trabajamos sobre el FloatBuffer existente.
     */
    private fun fillVBO(tNow: Float, orbitalSpeedMul: Float) {
        vboData.position(0)
        val arr = vboData
        // Disturb radius of influence in NDC
        val dr2max = 0.15f * 0.15f
        for (i in 0 until count) {
            val ang = phase[i] + omega[i] * orbitalSpeedMul * tNow
            val cs = cos(ang)
            val sn = sin(ang)
            // Inclinación: rotar la elipse un poquito
            val tcos = cos(tilt[i])
            val tsin = sin(tilt[i])
            val px0 = rx[i] * cs
            val py0 = ry[i] * sn
            var x = centerNdcX + (px0 * tcos - py0 * tsin)
            var y = centerNdcY + (px0 * tsin + py0 * tcos)

            // Disturbance: empuja partículas hacia afuera
            if (disturbStrength > 0.001f) {
                val dx = x - disturbX
                val dy = y - disturbY
                val d2 = dx * dx + dy * dy
                if (d2 < dr2max) {
                    val push = (1f - d2 / dr2max) * disturbStrength * 0.06f
                    x += dx * push * 8f
                    y += dy * push * 8f
                }
            }

            arr.put(x); arr.put(y)
            arr.put(size[i])
            arr.put(alpha[i])
            arr.put(r[i]); arr.put(g[i]); arr.put(b[i])
        }
        arr.position(0)
    }

    /**
     * Dibuja todas las partículas + microchispas.
     */
    fun render(tNow: Float, orbitalSpeedMul: Float, brightnessMul: Float) {
        val p = program ?: return
        fillVBO(tNow, orbitalSpeedMul)

        p.use()
        // Trails: blend additive con ligera persistencia (controlada por alpha global)
        if (trails) {
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        } else {
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        }
        GLES20.glEnable(GLES20.GL_BLEND)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sparkTexture)
        GLES20.glUniform1i(p.uniform("uTex"), 0)
        GLES20.glUniform1f(p.uniform("uBrightness"), brightnessMul)
        GLES20.glUniform1f(p.uniform("uAspect"), aspect)
        GLES20.glUniform1f(p.uniform("uPixelScale"), 1.0f)

        val aPos = p.attrib("aPos")
        val aSize = p.attrib("aSize")
        val aAlpha = p.attrib("aAlpha")
        val aColor = p.attrib("aColor")

        val byteStride = stride * 4
        vboData.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, byteStride, vboData)
        vboData.position(2)
        GLES20.glEnableVertexAttribArray(aSize)
        GLES20.glVertexAttribPointer(aSize, 1, GLES20.GL_FLOAT, false, byteStride, vboData)
        vboData.position(3)
        GLES20.glEnableVertexAttribArray(aAlpha)
        GLES20.glVertexAttribPointer(aAlpha, 1, GLES20.GL_FLOAT, false, byteStride, vboData)
        vboData.position(4)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, byteStride, vboData)

        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, count)

        // === Microchispas (usar mismo shader, otro buffer) ===
        renderSparks(p, brightnessMul)

        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aSize)
        GLES20.glDisableVertexAttribArray(aAlpha)
        GLES20.glDisableVertexAttribArray(aColor)
    }

    // Buffer reutilizado para sparks
    private val sparkBuf: FloatBuffer = ByteBuffer.allocateDirect(sparkMax * stride * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    private fun renderSparks(p: ShaderProgram, brightnessMul: Float) {
        if (sparkAlive == 0) return
        var alive = 0
        sparkBuf.position(0)
        for (i in 0 until sparkAlive) {
            if (sparkLife[i] <= 0f) continue
            val t = sparkLife[i] / sparkMaxLife[i]
            // fade in al inicio, fade out al final
            val af = if (t > 0.8f) (1f - t) / 0.2f else (t / 0.8f).coerceAtMost(1f)
            sparkBuf.put(sparkX[i]); sparkBuf.put(sparkY[i])
            sparkBuf.put(6f + (1f - t) * 4f)
            sparkBuf.put(0.85f * af)
            // tinte verde-blanco
            sparkBuf.put(0.85f); sparkBuf.put(1.0f); sparkBuf.put(0.92f)
            alive++
        }
        if (alive == 0) return
        sparkBuf.position(0)

        val aPos = p.attrib("aPos")
        val aSize = p.attrib("aSize")
        val aAlpha = p.attrib("aAlpha")
        val aColor = p.attrib("aColor")
        val byteStride = stride * 4
        sparkBuf.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, byteStride, sparkBuf)
        sparkBuf.position(2)
        GLES20.glVertexAttribPointer(aSize, 1, GLES20.GL_FLOAT, false, byteStride, sparkBuf)
        sparkBuf.position(3)
        GLES20.glVertexAttribPointer(aAlpha, 1, GLES20.GL_FLOAT, false, byteStride, sparkBuf)
        sparkBuf.position(4)
        GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, byteStride, sparkBuf)

        // Additive para chispas siempre
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, alive)
    }

    /** Genera el bitmap radial de la chispa (centro brillante, halo suave). */
    private fun buildSparkBitmap(): Bitmap {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val cx = size / 2f
        val cy = size / 2f
        val grad = RadialGradient(
            cx, cy, cx,
            intArrayOf(
                Color.argb(255, 255, 255, 255),
                Color.argb(220, 220, 255, 240),
                Color.argb(90, 80, 220, 160),
                Color.argb(0, 0, 0, 0)
            ),
            floatArrayOf(0.0f, 0.18f, 0.55f, 1.0f),
            Shader.TileMode.CLAMP
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = grad }
        c.drawCircle(cx, cy, cx, paint)
        return bmp
    }

    companion object {
        // === Vertex Shader ===
        // Recibe posición en NDC (-1..1), tamaño en píxeles, alpha y color.
        // Calcula gl_PointSize en píxeles directos. uAspect se podría usar
        // para corregir formas si fuera necesario.
        private const val VERT = """
            attribute vec2 aPos;
            attribute float aSize;
            attribute float aAlpha;
            attribute vec3 aColor;
            uniform float uPixelScale;
            varying float vAlpha;
            varying vec3 vColor;
            void main() {
                gl_Position = vec4(aPos, 0.0, 1.0);
                gl_PointSize = aSize * uPixelScale;
                vAlpha = aAlpha;
                vColor = aColor;
            }
        """

        // === Fragment Shader ===
        // Muestrea la textura de chispa con gl_PointCoord.
        // Aplica color tintado y brillo global.
        private const val FRAG = """
            precision mediump float;
            uniform sampler2D uTex;
            uniform float uBrightness;
            uniform float uAspect;
            varying float vAlpha;
            varying vec3 vColor;
            void main() {
                vec4 t = texture2D(uTex, gl_PointCoord);
                vec3 col = vColor * t.rgb * uBrightness;
                float a = t.a * vAlpha;
                gl_FragColor = vec4(col * a, a);
            }
        """
    }
}
