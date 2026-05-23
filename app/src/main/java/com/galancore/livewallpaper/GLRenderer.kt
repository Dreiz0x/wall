package com.galancore.livewallpaper

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * GLRenderer
 *
 * Pipeline visual (de fondo a frente):
 *   1. clear obsidiana profunda
 *   2. fondo (gargantua_mobile_base.png) con shader:
 *        - centerCrop UV
 *        - distorsión gravitacional radial
 *        - halo respirante alrededor del núcleo
 *        - pulso del núcleo (oscurecimiento + pulso interior sutil)
 *        - microflash global (multiplicador puntual)
 *        - niebla procedural (value noise) verde-oscura
 *   3. partículas orbitales (capas)
 *   4. microchispas (dentro de ParticleSystem)
 *   5. glifos laterales (si activo)
 *   6. ripples táctiles
 *
 * Notas de rendimiento:
 *  - Cero allocations en onDrawFrame.
 *  - Buffers FloatBuffer reutilizados.
 *  - GL_BLEND siempre activo, blendFunc cambia por capa.
 *  - Sin depth test (todo es 2D).
 */
class GLRenderer(
    private val ctx: Context
) : GLSurfaceView.Renderer {

    // === Tiempo ===
    private var t0Ms: Long = 0L
    private var lastFrameNs: Long = 0L
    var deltaSec: Float = 0f; private set
    var elapsedSec: Float = 0f; private set

    // === Dimensiones ===
    private var viewW = 1
    private var viewH = 1
    private var aspect = 9f / 16f

    // === Recursos GL ===
    private var bgTexture = 0
    private var bgProgram: ShaderProgram? = null
    private lateinit var fullQuadBuf: FloatBuffer

    // === Sistemas ===
    private var particles: ParticleSystem? = null
    private var pulser: PulseController = PulseController(1f, 1f, 3000L, 8000L)
    private var glyphs: GlyphRain? = null
    private var ripples: TouchRipple? = null

    // === Estado runtime ===
    @Volatile private var profile: PerformanceConfig.Profile = PerformanceConfig.MEDIUM
    @Volatile private var pendingReconfig = true

    // Centro del núcleo en UV de la textura base (0..1).
    // La imagen colocada tiene Gargantúa ligeramente abajo del centro.
    private val coreUv = floatArrayOf(0.50f, 0.50f)
    // Radio aproximado del disco/anillo en UV.
    private val ringUvRadius = 0.22f

    // Centro y radio del núcleo en NDC (derivados por aspect + centerCrop)
    private val coreNdc = floatArrayOf(0f, 0f)
    private var ringNdcRadius = 0.32f

    // Tamaño real de la textura base (para calcular el centerCrop)
    private var texW = 1
    private var texH = 1

    fun setProfile(p: PerformanceConfig.Profile) {
        profile = p
        pendingReconfig = true
    }

    fun spawnTouch(ndcX: Float, ndcY: Float) {
        val p = profile
        val strength = (p.touchSensitivity).coerceIn(0f, 2f)
        ripples?.spawn(ndcX, ndcY, elapsedSec)
        particles?.applyDisturbance(ndcX, ndcY, strength)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glClearColor(0.018f, 0.022f, 0.026f, 1f)

        // Cargar textura base
        val bm = android.graphics.BitmapFactory.decodeResource(
            ctx.resources,
            R.drawable.gargantua_mobile_base,
            android.graphics.BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
        ) ?: throw RuntimeException("gargantua_mobile_base.png no se pudo cargar")
        texW = bm.width
        texH = bm.height
        bgTexture = TextureLoader.loadFromBitmap(bm, mipmap = true)
        bm.recycle()

        // Quad fullscreen
        val verts = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f
        )
        fullQuadBuf = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply { put(verts); position(0) }

        bgProgram = ShaderProgram(BG_VERT, BG_FRAG)

        t0Ms = SystemClock.uptimeMillis()
        lastFrameNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width
        viewH = height
        aspect = width.toFloat() / height.toFloat()
        GLES20.glViewport(0, 0, width, height)
        // Recalcular el centro del núcleo en NDC (centerCrop)
        // El centro de la textura en UV mapea a NDC (0,0). Es así porque
        // hacemos crop simétrico.
        coreNdc[0] = (coreUv[0] - 0.5f) * 2f
        coreNdc[1] = -(coreUv[1] - 0.5f) * 2f
        // ringNdcRadius: radio en NDC tomando la dimensión vertical (la dominante en 9:16)
        // El centerCrop preserva la pantalla; tomamos un valor visual estable.
        ringNdcRadius = ringUvRadius * 1.5f // ajustado empíricamente para 9:16
        rebuildDynamicSystems()
    }

    private fun rebuildDynamicSystems() {
        // Liberar y recrear sistemas dependientes de aspect / count
        particles?.release()
        glyphs?.release()
        ripples?.release()

        val p = profile
        particles = ParticleSystem(
            count = p.particleCount,
            centerNdcX = coreNdc[0],
            centerNdcY = coreNdc[1],
            ringRadiusNdc = ringNdcRadius,
            aspect = aspect,
            trails = p.trailsEnabled
        ).also { it.setupGL() }

        if (p.glyphEnabled && p.glyphOpacity > 0.01f) {
            glyphs = GlyphRain(
                side = if (p.glyphSide == 1) 1 else 0,
                opacity = p.glyphOpacity,
                speed = p.glyphSpeed,
                density = p.glyphDensity,
                aspect = aspect
            ).also { it.setupGL() }
        } else {
            glyphs = null
        }

        ripples = TouchRipple(aspect).also { it.setupGL() }

        pulser.reconfigure(
            p.pulseIntensity, p.flashIntensity,
            p.flashMinIntervalMs, p.flashMaxIntervalMs
        )
        pendingReconfig = false
    }

    override fun onDrawFrame(gl: GL10?) {
        if (pendingReconfig) rebuildDynamicSystems()

        val nowNs = System.nanoTime()
        deltaSec = ((nowNs - lastFrameNs) / 1e9f).coerceIn(0.001f, 0.1f)
        lastFrameNs = nowNs
        val tMs = SystemClock.uptimeMillis() - t0Ms
        elapsedSec = tMs / 1000f

        val p = profile

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        // === 1. Fondo + halo + pulso + flash + niebla + distorsión ===
        val pulse = pulser.pulseValue(elapsedSec)
        val flash = pulser.flashValue(tMs)
        drawBackground(elapsedSec, pulse, flash, p)

        // === 2. Partículas + microchispas ===
        particles?.let {
            it.update(deltaSec, elapsedSec, 1f)
            // Brillo global: las partículas reciben más brillo en el flash
            val brightnessMul = 1f + flash * 0.8f
            it.render(elapsedSec, p.orbitalSpeed, brightnessMul)
        }

        // === 3. Glifos ===
        glyphs?.let {
            it.update(deltaSec)
            it.render(elapsedSec)
        }

        // === 4. Ripples ===
        ripples?.render(elapsedSec)
    }

    private fun drawBackground(
        t: Float, pulse: Float, flash: Float,
        p: PerformanceConfig.Profile
    ) {
        val prog = bgProgram ?: return
        prog.use()
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ZERO) // sobrescribir; es el fondo
        GLES20.glDisable(GLES20.GL_BLEND)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgTexture)
        GLES20.glUniform1i(prog.uniform("uTex"), 0)
        // Ratios para centerCrop
        val screenAspect = aspect
        val texAspect = texW.toFloat() / texH.toFloat()
        GLES20.glUniform1f(prog.uniform("uScreenAspect"), screenAspect)
        GLES20.glUniform1f(prog.uniform("uTexAspect"), texAspect)

        GLES20.glUniform1f(prog.uniform("uTime"), t)
        GLES20.glUniform2fv(prog.uniform("uCore"), 1, coreUv, 0)
        GLES20.glUniform1f(prog.uniform("uRingR"), ringUvRadius)

        GLES20.glUniform1f(prog.uniform("uPulse"), pulse)
        GLES20.glUniform1f(prog.uniform("uFlash"), flash)
        GLES20.glUniform1f(prog.uniform("uHalo"), p.haloIntensity)
        GLES20.glUniform1f(prog.uniform("uFog"), p.fogIntensity)
        GLES20.glUniform1f(prog.uniform("uDistort"), p.distortionStrength)

        val aPos = prog.attrib("aPos")
        fullQuadBuf.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, fullQuadBuf)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)

        GLES20.glEnable(GLES20.GL_BLEND)
    }

    fun release() {
        particles?.release(); particles = null
        glyphs?.release(); glyphs = null
        ripples?.release(); ripples = null
        bgProgram?.release(); bgProgram = null
        TextureLoader.deleteTexture(bgTexture); bgTexture = 0
    }

    companion object {
        // ===== Shader del fondo =====
        // Hace centerCrop, distorsión gravitacional, halo respirante,
        // niebla procedural (value noise) y aplica pulse/flash.
        private const val BG_VERT = """
            attribute vec2 aPos;
            varying vec2 vNdc;
            void main() {
                vNdc = aPos;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """

        private const val BG_FRAG = """
            precision mediump float;
            uniform sampler2D uTex;
            uniform float uScreenAspect; // w/h pantalla
            uniform float uTexAspect;    // w/h textura
            uniform float uTime;
            uniform vec2  uCore;         // centro del núcleo en UV de la textura
            uniform float uRingR;        // radio del anillo en UV
            uniform float uPulse;        // 0..1.5 pulse de núcleo
            uniform float uFlash;        // 0..1.5 microflash
            uniform float uHalo;         // 0..1.5 intensidad halo
            uniform float uFog;          // 0..1
            uniform float uDistort;      // 0..1 fuerza distorsión gravitacional
            varying vec2 vNdc;

            // ====== Hash + value noise barato ======
            float hash(vec2 p) {
                p = fract(p * vec2(123.34, 456.21));
                p += dot(p, p + 45.32);
                return fract(p.x * p.y);
            }
            float vnoise(vec2 p) {
                vec2 i = floor(p);
                vec2 f = fract(p);
                float a = hash(i);
                float b = hash(i + vec2(1.0, 0.0));
                float c = hash(i + vec2(0.0, 1.0));
                float d = hash(i + vec2(1.0, 1.0));
                vec2 u = f * f * (3.0 - 2.0 * f);
                return mix(a, b, u.x) + (c - a) * u.y * (1.0 - u.x) + (d - b) * u.x * u.y;
            }
            float fbm(vec2 p) {
                float v = 0.0;
                float a = 0.5;
                for (int i = 0; i < 4; i++) {
                    v += a * vnoise(p);
                    p *= 2.02;
                    a *= 0.5;
                }
                return v;
            }

            // ====== centerCrop (cover): NDC -> UV de la textura ======
            // Mapea pantalla a la textura preservando aspect (modo cover):
            // - Si screen es más ancho que la textura, usamos todo el ancho y recortamos arriba/abajo.
            // - Si screen es más alto, usamos toda la altura y recortamos a los lados.
            vec2 coverUV(vec2 ndc) {
                // GLUtils.texImage2D deja origen UV en top-left -> invertimos Y al mapear desde NDC.
                vec2 uv = vec2(ndc.x * 0.5 + 0.5, 1.0 - (ndc.y * 0.5 + 0.5));
                float sa = uScreenAspect;
                float ta = uTexAspect;
                if (sa > ta) {
                    // pantalla más ancha que textura -> usar todo el ancho de la textura, recortar Y
                    float scale = ta / sa; // < 1
                    uv.y = (uv.y - 0.5) * scale + 0.5;
                } else {
                    // pantalla más alta o igual -> usar toda la altura, recortar X
                    float scale = sa / ta; // <= 1
                    uv.x = (uv.x - 0.5) * scale + 0.5;
                }
                return uv;
            }

            void main() {
                // === UV con centerCrop ===
                vec2 uv = coverUV(vNdc);

                // === Distorsión gravitacional radial (lensing falso) ===
                // Calculamos distancia al núcleo en UV pero corregida por aspect
                // para que la "lente" sea circular en pantalla.
                vec2 toCore = uv - uCore;
                // corrección de aspecto en el espacio UV de la textura
                vec2 toCoreScreen = vec2(toCore.x * uTexAspect, toCore.y);
                float dCore = length(toCoreScreen);

                // Factor de lensing: máximo cerca del anillo, cae con la distancia.
                float ringR = uRingR;
                float lensFalloff = exp(-pow((dCore - ringR * 0.55) * 4.0, 2.0));
                float lensStrength = uDistort * 0.022 * (1.0 + uPulse * 0.6 + uFlash * 1.2);
                // Dirección: empujar hacia el núcleo (refracción)
                vec2 lensDir = -normalize(toCore + vec2(0.0001));
                vec2 uvLens = uv + lensDir * lensStrength * lensFalloff;

                vec3 baseCol = texture2D(uTex, uvLens).rgb;

                // === Halo respirante ===
                // Anillo gaussiano en torno a ringR, con ruido temporal para variación.
                float haloPhase = uTime * 0.18 + fbm(vec2(uTime * 0.05, 0.0)) * 0.8;
                float halo = exp(-pow((dCore - ringR * 0.98) / 0.045, 2.0));
                // Modulación respiratoria
                float breath = 0.55 + 0.45 * sin(haloPhase);
                breath = mix(breath, fbm(vec2(uTime * 0.3, dCore * 5.0)), 0.25);
                halo *= breath;
                vec3 haloColor = mix(vec3(0.10, 0.92, 0.62), vec3(0.92, 1.0, 0.96), 0.35);
                baseCol += haloColor * halo * uHalo * 0.55;

                // === Pulso del núcleo: oscurece el centro y añade un sutil rim ===
                float coreMask = exp(-pow(dCore / (ringR * 0.55), 2.0));
                // Oscurecer el centro (Gargantúa absorbe)
                baseCol *= mix(1.0, 0.55, coreMask * 0.85);
                // Pulso suave: brillo interno mínimo
                float corePulse = coreMask * uPulse * 0.18;
                baseCol += vec3(0.08, 0.55, 0.36) * corePulse;

                // === Microflash ===
                // Pico breve verde-blanco proyectado desde el anillo hacia afuera.
                float flashRing = exp(-pow((dCore - ringR) / 0.10, 2.0));
                vec3 flashCol = vec3(0.65, 1.0, 0.86);
                baseCol += flashCol * flashRing * uFlash * 0.9;
                // Add un destello global muy leve
                baseCol += flashCol * uFlash * 0.05;

                // === Niebla cósmica procedural ===
                // FBM lento en coordenadas grandes, color grafito-verde.
                vec2 fogUV = vNdc * 1.4 + vec2(uTime * 0.015, uTime * 0.008);
                float n1 = fbm(fogUV);
                float n2 = fbm(fogUV * 1.8 + 3.7);
                float fogMask = smoothstep(0.35, 0.95, n1 * 0.6 + n2 * 0.5);
                // La niebla está sobre todo en los bordes, no tapa el centro
                float vignette = smoothstep(0.0, 0.6, dCore);
                vec3 fogCol = mix(vec3(0.025, 0.10, 0.07), vec3(0.06, 0.18, 0.13), n2);
                baseCol = mix(baseCol, baseCol + fogCol * 0.85, fogMask * vignette * uFog);

                // === Tone shaping ligero ===
                // Aumentar contraste muy sutil y bajar shadows un pelín para premium feel.
                baseCol = pow(baseCol, vec3(0.96));
                baseCol *= 1.02;

                gl_FragColor = vec4(baseCol, 1.0);
            }
        """
    }
}
