package com.galancore.livewallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.random.Random

/**
 * GlyphRain
 *
 * Cascada vertical lateral de glifos (símbolos sin sentido).
 * - Genera un atlas en runtime usando Canvas/Paint con caracteres aleatorios.
 * - Cada columna tiene una "cinta" de glifos que se desplaza hacia abajo.
 * - Renderizado con quads texturizados.
 * - Difuminado simulado con baja opacidad + tamaño grande + mipmaps.
 * - Configurable: lado, opacidad, velocidad, densidad.
 *
 * No es Matrix literal: usa Unicode raro (matemática, runas, katakana mezclados)
 * y movimiento lento, sin saltos discretos.
 */
class GlyphRain(
    private val side: Int,         // 0 izq, 1 der
    private val opacity: Float,
    private val speed: Float,
    private val density: Float,    // 0..1
    private val aspect: Float
) {

    // Atlas 8x8 = 64 glifos
    private val atlasGrid = 8
    private val totalGlyphs = atlasGrid * atlasGrid

    private var atlasTexture = 0
    private var program: ShaderProgram? = null

    // Cada glifo en pantalla: posicion x,y NDC, size, alpha, indiceAtlas
    private data class GlyphInstance(
        var x: Float, var y: Float,
        var size: Float, var alpha: Float,
        var idx: Int,
        var vy: Float
    )
    private val instances: ArrayList<GlyphInstance>

    // Per-quad: 6 vértices (2 triángulos), cada uno con pos(2) + uv(2) + alpha(1) = 5 floats
    private val floatsPerVertex = 5
    private val vertsPerGlyph = 6
    private val buf: FloatBuffer

    init {
        val maxCount = (60 * density).toInt().coerceIn(8, 120)
        instances = ArrayList(maxCount)
        val rng = Random.Default
        // banda lateral: ocupa aprox 22% del ancho
        val bandW = 0.44f // en NDC (de -0.22 a +0.22 dentro de su lado)
        val xCenter = if (side == 1) 0.78f else -0.78f
        for (i in 0 until maxCount) {
            val x = xCenter + (rng.nextFloat() - 0.5f) * bandW
            val y = -1.2f + rng.nextFloat() * 2.4f // empezamos repartidos
            val s = 0.07f + rng.nextFloat() * 0.09f
            val a = (0.4f + rng.nextFloat() * 0.6f)
            val vy = -(0.05f + rng.nextFloat() * 0.10f) // hacia abajo
            instances.add(GlyphInstance(x, y, s, a, rng.nextInt(totalGlyphs), vy))
        }
        buf = ByteBuffer.allocateDirect(instances.size * vertsPerGlyph * floatsPerVertex * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
    }

    fun setupGL() {
        program = ShaderProgram(VERT, FRAG)
        atlasTexture = TextureLoader.loadFromBitmap(buildAtlasBitmap(), mipmap = true)
    }

    fun release() {
        program?.release(); program = null
        TextureLoader.deleteTexture(atlasTexture); atlasTexture = 0
    }

    fun update(dt: Float) {
        val rng = Random.Default
        for (i in instances.indices) {
            val g = instances[i]
            g.y += g.vy * speed * dt
            if (g.y < -1.25f) {
                // wrap arriba con reseed
                g.y = 1.25f + rng.nextFloat() * 0.4f
                g.idx = rng.nextInt(totalGlyphs)
                // pequeñas variaciones para que no parezca mecánico
                g.alpha = (0.4f + rng.nextFloat() * 0.6f)
                g.size = 0.07f + rng.nextFloat() * 0.09f
            }
            // pequeño flicker
            if (rng.nextFloat() < 0.02f) {
                g.idx = rng.nextInt(totalGlyphs)
            }
        }
    }

    fun render(tNow: Float) {
        val p = program ?: return
        // Construir VBO
        buf.position(0)
        for (g in instances) {
            val halfW = g.size * 0.5f
            val halfH = g.size * 0.5f * aspect // mantener forma cuadrada visual
            val cellU = 1f / atlasGrid
            val ux = (g.idx % atlasGrid) * cellU
            val uy = (g.idx / atlasGrid) * cellU
            // dos triángulos (TL, BL, BR) y (TL, BR, TR)
            // TL
            buf.put(g.x - halfW); buf.put(g.y + halfH); buf.put(ux); buf.put(uy); buf.put(g.alpha)
            // BL
            buf.put(g.x - halfW); buf.put(g.y - halfH); buf.put(ux); buf.put(uy + cellU); buf.put(g.alpha)
            // BR
            buf.put(g.x + halfW); buf.put(g.y - halfH); buf.put(ux + cellU); buf.put(uy + cellU); buf.put(g.alpha)
            // TL
            buf.put(g.x - halfW); buf.put(g.y + halfH); buf.put(ux); buf.put(uy); buf.put(g.alpha)
            // BR
            buf.put(g.x + halfW); buf.put(g.y - halfH); buf.put(ux + cellU); buf.put(uy + cellU); buf.put(g.alpha)
            // TR
            buf.put(g.x + halfW); buf.put(g.y + halfH); buf.put(ux + cellU); buf.put(uy); buf.put(g.alpha)
        }
        buf.position(0)

        p.use()
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, atlasTexture)
        GLES20.glUniform1i(p.uniform("uTex"), 0)
        GLES20.glUniform1f(p.uniform("uOpacity"), opacity)

        val byteStride = floatsPerVertex * 4
        val aPos = p.attrib("aPos")
        val aUv = p.attrib("aUv")
        val aAlpha = p.attrib("aAlpha")

        buf.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, byteStride, buf)
        buf.position(2)
        GLES20.glEnableVertexAttribArray(aUv)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, byteStride, buf)
        buf.position(4)
        GLES20.glEnableVertexAttribArray(aAlpha)
        GLES20.glVertexAttribPointer(aAlpha, 1, GLES20.GL_FLOAT, false, byteStride, buf)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, instances.size * vertsPerGlyph)

        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aUv)
        GLES20.glDisableVertexAttribArray(aAlpha)
    }

    /**
     * Construye un atlas 512x512 con 64 glifos (8x8).
     * Caracteres: matemáticos, símbolos, runas, katakana, hex raros.
     */
    private fun buildAtlasBitmap(): Bitmap {
        val size = 512
        val cell = size / atlasGrid // 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(255, 200, 255, 235)
            textAlign = Paint.Align.CENTER
            textSize = cell * 0.72f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val glyphPool = listOf(
            "∆","Ω","Φ","Σ","Ψ","Π","ξ","∇","∂","∞","∮","∫","≡","≜","⊕","⊗",
            "⌬","◊","◈","◉","◎","☌","☍","☉","☊","☋","⚝","✶","✷","✸","✹","✺",
            "ア","カ","サ","タ","ナ","ハ","マ","ヤ","ラ","ワ","ン","ヲ","ル","ク","ノ","ホ",
            "0","1","X","Z","A","V","R","E","F","#","%","@","§","¶","µ","þ"
        ).take(totalGlyphs)
        for (i in 0 until totalGlyphs) {
            val gx = i % atlasGrid
            val gy = i / atlasGrid
            val cx = gx * cell + cell / 2f
            val cy = gy * cell + cell * 0.72f
            c.drawText(glyphPool[i], cx, cy, paint)
        }
        return bmp
    }

    companion object {
        private const val VERT = """
            attribute vec2 aPos;
            attribute vec2 aUv;
            attribute float aAlpha;
            varying vec2 vUv;
            varying float vAlpha;
            void main() {
                vUv = aUv;
                vAlpha = aAlpha;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """
        // Difuminado simulado: muestreamos textura y bajamos saturación.
        // Tinte verde-blanco apagado.
        private const val FRAG = """
            precision mediump float;
            uniform sampler2D uTex;
            uniform float uOpacity;
            varying vec2 vUv;
            varying float vAlpha;
            void main() {
                vec4 t = texture2D(uTex, vUv);
                vec3 tint = mix(vec3(0.6, 1.0, 0.82), vec3(0.85, 1.0, 0.95), 0.3);
                float a = t.a * vAlpha * uOpacity;
                gl_FragColor = vec4(tint * a, a);
            }
        """
    }
}
