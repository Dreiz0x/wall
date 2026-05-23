package com.galancore.livewallpaper

import android.content.SharedPreferences
import android.opengl.GLSurfaceView
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.preference.PreferenceManager

/**
 * GalanWallpaperService
 *
 * Hereda de WallpaperService.
 * Cada vez que el sistema necesita un wallpaper instance, llama a onCreateEngine.
 * Cada Engine maneja una superficie (puede haber preview y "real" al mismo tiempo).
 *
 * Truco clásico y robusto: usamos GLSurfaceView pero lo subclasificamos para
 * forzar que use el SurfaceHolder del Engine en lugar del suyo propio. Esto
 * nos da:
 *   - manejo automático de EGL context, context loss, threading GL
 *   - render bajo demanda con setRenderMode
 *   - pausa/resume cuando el wallpaper no está visible
 */
class GalanWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = GalanWallpaperEngine()

    inner class GalanWallpaperEngine : Engine(),
        SharedPreferences.OnSharedPreferenceChangeListener {

        // GLSurfaceView que delega su SurfaceHolder al engine
        private lateinit var glView: WallpaperGLSurfaceView
        private lateinit var renderer: GLRenderer

        // Tiempo entre frames para limitar FPS
        private var targetFrameNanos = 1_000_000_000L / 30L
        private var lastFrameAtNs = 0L

        override fun onCreate(surfaceHolder: SurfaceHolder?) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)

            glView = WallpaperGLSurfaceView(this@GalanWallpaperService)
            glView.setEGLContextClientVersion(2)
            // No queremos depth/stencil — ahorramos memoria.
            glView.setEGLConfigChooser(8, 8, 8, 8, 0, 0)
            glView.preserveEGLContextOnPause = true

            renderer = GLRenderer(this@GalanWallpaperService)
            applyProfileFromPrefs()
            glView.setRenderer(renderer)
            // Render continuo, pero limitamos FPS por sleep ligero dentro del runnable de frame.
            glView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY

            PreferenceManager.getDefaultSharedPreferences(this@GalanWallpaperService)
                .registerOnSharedPreferenceChangeListener(this)
        }

        private fun applyProfileFromPrefs() {
            val profile = PerformanceConfig.resolveProfile(this@GalanWallpaperService)
            renderer.setProfile(profile)
            targetFrameNanos = 1_000_000_000L / profile.targetFps.coerceIn(15, 90).toLong()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            if (visible) {
                glView.onResume()
            } else {
                glView.onPause()
            }
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder?) {
            super.onSurfaceRedrawNeeded(holder)
            glView.requestRender()
        }

        // NOTA: NO retransmitimos manualmente surfaceCreated/Changed/Destroyed
        // a glView. Como nuestra subclase WallpaperGLSurfaceView devuelve el
        // SurfaceHolder del Engine vía getHolder(), el GLSurfaceView ya está
        // registrado como callback de ese holder y recibe los eventos.

        override fun onTouchEvent(event: MotionEvent?) {
            super.onTouchEvent(event)
            event ?: return
            if (event.action != MotionEvent.ACTION_DOWN &&
                event.action != MotionEvent.ACTION_MOVE) return
            // Convertir touch a NDC
            val w = glView.width.coerceAtLeast(1)
            val h = glView.height.coerceAtLeast(1)
            val ndcX = (event.x / w) * 2f - 1f
            val ndcY = -((event.y / h) * 2f - 1f)
            glView.queueEvent {
                renderer.spawnTouch(ndcX, ndcY)
            }
        }

        override fun onDestroy() {
            PreferenceManager.getDefaultSharedPreferences(this@GalanWallpaperService)
                .unregisterOnSharedPreferenceChangeListener(this)
            glView.queueEvent { renderer.release() }
            glView.onDestroy()
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
            // Reaplicar perfil cuando el usuario cambie cualquier ajuste
            applyProfileFromPrefs()
        }

        /**
         * GLSurfaceView subclase que entrega el SurfaceHolder del Engine al
         * sistema GL. Este es el patrón canónico documentado por Google para
         * usar GLSurfaceView dentro de WallpaperService.
         */
        inner class WallpaperGLSurfaceView(ctx: android.content.Context) : GLSurfaceView(ctx) {
            override fun getHolder(): SurfaceHolder = surfaceHolder
            fun onDestroy() { super.onDetachedFromWindow() }
        }
    }
}
