package com.galancore.livewallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.galancore.livewallpaper.databinding.ActivityMainBinding

/**
 * MainActivity
 *
 * Pantalla simple de ajustes + botón "Aplicar como fondo animado".
 * Todos los cambios se persisten en SharedPreferences y el wallpaper
 * los escucha en vivo (OnSharedPreferenceChangeListener).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        setupModeButtons()
        setupSliders()
        setupGlyphSide()

        b.btnApply.setOnClickListener { applyWallpaper() }
        b.btnReset.setOnClickListener {
            PerformanceConfig.clearOverrides(this)
            recreate()
        }
    }

    private fun setupModeButtons() {
        val mode = PerformanceConfig.getMode(this)
        b.modeGroup.check(when (mode) {
            PerformanceConfig.Mode.LOW -> R.id.modeLow
            PerformanceConfig.Mode.MEDIUM -> R.id.modeMedium
            PerformanceConfig.Mode.ULTRA -> R.id.modeUltra
        })
        b.modeGroup.setOnCheckedChangeListener { _, checkedId ->
            val m = when (checkedId) {
                R.id.modeLow -> PerformanceConfig.Mode.LOW
                R.id.modeUltra -> PerformanceConfig.Mode.ULTRA
                else -> PerformanceConfig.Mode.MEDIUM
            }
            PerformanceConfig.setMode(this, m)
            // limpiar overrides para que el modo se aplique completo
            PerformanceConfig.clearOverrides(this)
            PerformanceConfig.setMode(this, m)
            recreate()
        }
    }

    private fun setupGlyphSide() {
        val prof = PerformanceConfig.resolveProfile(this)
        // -1 off, 0 izq, 1 der
        b.glyphGroup.check(when {
            !prof.glyphEnabled -> R.id.glyphOff
            prof.glyphSide == 1 -> R.id.glyphRight
            else -> R.id.glyphLeft
        })
        b.glyphGroup.setOnCheckedChangeListener { _, checkedId ->
            val side = when (checkedId) {
                R.id.glyphOff -> -1
                R.id.glyphRight -> 1
                else -> 0
            }
            PerformanceConfig.savePref(this, PerformanceConfig.Keys.GLYPH_SIDE, side)
        }
    }

    private fun setupSliders() {
        val p = PerformanceConfig.resolveProfile(this)

        bindSeek(b.seekFps, b.lblFps, p.targetFps.toFloat(), 15f, 90f) { v ->
            val i = v.toInt()
            PerformanceConfig.savePref(this, PerformanceConfig.Keys.FPS, i)
            "FPS: $i"
        }
        bindSeek(b.seekParticles, b.lblParticles, p.particleCount.toFloat(), 60f, 1400f) { v ->
            val i = v.toInt()
            PerformanceConfig.savePref(this, PerformanceConfig.Keys.PARTICLES, i)
            "Partículas: $i"
        }
        bindSeekF(b.seekOrbital, b.lblOrbital, p.orbitalSpeed, 0.2f, 2.0f, "Velocidad orbital",
            PerformanceConfig.Keys.ORBITAL)
        bindSeekF(b.seekHalo, b.lblHalo, p.haloIntensity, 0.0f, 1.5f, "Halo",
            PerformanceConfig.Keys.HALO)
        bindSeekF(b.seekPulse, b.lblPulse, p.pulseIntensity, 0.0f, 1.5f, "Pulso",
            PerformanceConfig.Keys.PULSE)
        bindSeekF(b.seekFlash, b.lblFlash, p.flashIntensity, 0.0f, 1.5f, "Microflash",
            PerformanceConfig.Keys.FLASH)
        bindSeekF(b.seekGlyphOpacity, b.lblGlyphOpacity, p.glyphOpacity, 0.0f, 0.6f, "Glifos op.",
            PerformanceConfig.Keys.GLYPH_OPACITY)
        bindSeekF(b.seekGlyphSpeed, b.lblGlyphSpeed, p.glyphSpeed, 0.2f, 2.0f, "Glifos vel.",
            PerformanceConfig.Keys.GLYPH_SPEED)
        bindSeekF(b.seekGlyphDensity, b.lblGlyphDensity, p.glyphDensity, 0.1f, 1.0f, "Glifos den.",
            PerformanceConfig.Keys.GLYPH_DENSITY)
        bindSeekF(b.seekFog, b.lblFog, p.fogIntensity, 0.0f, 1.0f, "Niebla",
            PerformanceConfig.Keys.FOG)
        bindSeekF(b.seekTouch, b.lblTouch, p.touchSensitivity, 0.0f, 2.0f, "Toque",
            PerformanceConfig.Keys.TOUCH)
    }

    private fun bindSeek(seek: SeekBar, lbl: TextView, value: Float, min: Float, max: Float,
                         onChange: (Float) -> String) {
        val span = max - min
        seek.max = 1000
        seek.progress = (((value - min) / span) * 1000).toInt().coerceIn(0, 1000)
        lbl.text = onChange(value)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = min + (progress / 1000f) * span
                lbl.text = onChange(v)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun bindSeekF(seek: SeekBar, lbl: TextView, value: Float, min: Float, max: Float,
                          name: String, prefKey: String) {
        bindSeek(seek, lbl, value, min, max) { v ->
            PerformanceConfig.savePref(this, prefKey, v)
            String.format("%s: %.2f", name, v)
        }
    }

    private fun applyWallpaper() {
        val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
        intent.putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(this, GalanWallpaperService::class.java)
        )
        try {
            startActivity(intent)
        } catch (e: Exception) {
            // Fallback: abrir picker general
            startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        }
    }
}
