package com.galancore.livewallpaper

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager

/**
 * PerformanceConfig
 *
 * Constantes editables documentadas + lectura de SharedPreferences.
 * Si no hay valores guardados, se usan los DEFAULTS.
 *
 * Modos:
 *  - LOW:    ahorro de batería, partículas mínimas, FPS 30, sin glifos.
 *  - MEDIUM: recomendado, balance estético/batería, FPS 30.
 *  - ULTRA:  brutal, muchas partículas, FPS 60, todos los efectos al máximo.
 *
 * Recomendaciones de tuning:
 *  - En gama media (Snapdragon 6xx/7xx), MEDIUM corre fluido.
 *  - En flagship moderno, ULTRA a 60FPS no quema batería sensiblemente con pantalla AMOLED.
 *  - Si el dispositivo se calienta: bajar a MEDIUM o reducir particleCount a la mitad.
 */
object PerformanceConfig {

    enum class Mode { LOW, MEDIUM, ULTRA }

    // Resolución recomendada de gargantua_mobile_base.png: 1080x1920 (9:16) o 1440x2560.
    // PNG en drawable-nodpi para evitar reescalado por densidad.

    data class Profile(
        val targetFps: Int,
        val particleCount: Int,        // total entre todas las capas
        val orbitalSpeed: Float,       // multiplicador
        val haloIntensity: Float,      // 0..1.5
        val pulseIntensity: Float,     // 0..1.5
        val flashIntensity: Float,     // 0..1.5
        val flashMinIntervalMs: Long,  // intervalo mínimo entre microflashes
        val flashMaxIntervalMs: Long,  // intervalo máximo
        val glyphEnabled: Boolean,
        val glyphSide: Int,            // 0 izquierda, 1 derecha
        val glyphOpacity: Float,       // 0..1
        val glyphSpeed: Float,         // 0..2
        val glyphDensity: Float,       // 0..1
        val fogIntensity: Float,       // 0..1
        val touchSensitivity: Float,   // 0..2
        val distortionStrength: Float, // 0..1
        val trailsEnabled: Boolean
    )

    val LOW = Profile(
        targetFps = 30,
        particleCount = 180,
        orbitalSpeed = 0.6f,
        haloIntensity = 0.55f,
        pulseIntensity = 0.5f,
        flashIntensity = 0.5f,
        flashMinIntervalMs = 4500L,
        flashMaxIntervalMs = 11000L,
        glyphEnabled = false,
        glyphSide = 0,
        glyphOpacity = 0.0f,
        glyphSpeed = 0.7f,
        glyphDensity = 0.3f,
        fogIntensity = 0.35f,
        touchSensitivity = 0.7f,
        distortionStrength = 0.35f,
        trailsEnabled = false
    )

    val MEDIUM = Profile(
        targetFps = 30,
        particleCount = 420,
        orbitalSpeed = 0.85f,
        haloIntensity = 0.85f,
        pulseIntensity = 0.85f,
        flashIntensity = 0.9f,
        flashMinIntervalMs = 3000L,
        flashMaxIntervalMs = 8500L,
        glyphEnabled = true,
        glyphSide = 0,
        glyphOpacity = 0.22f,
        glyphSpeed = 0.9f,
        glyphDensity = 0.55f,
        fogIntensity = 0.6f,
        touchSensitivity = 1.0f,
        distortionStrength = 0.55f,
        trailsEnabled = true
    )

    val ULTRA = Profile(
        targetFps = 60,
        particleCount = 900,
        orbitalSpeed = 1.05f,
        haloIntensity = 1.15f,
        pulseIntensity = 1.1f,
        flashIntensity = 1.25f,
        flashMinIntervalMs = 2200L,
        flashMaxIntervalMs = 7000L,
        glyphEnabled = true,
        glyphSide = 0,
        glyphOpacity = 0.32f,
        glyphSpeed = 1.1f,
        glyphDensity = 0.85f,
        fogIntensity = 0.85f,
        touchSensitivity = 1.3f,
        distortionStrength = 0.75f,
        trailsEnabled = true
    )

    // === Claves de preferencias ===
    private const val KEY_MODE = "pref_mode"
    private const val KEY_FPS = "pref_fps"
    private const val KEY_PARTICLES = "pref_particles"
    private const val KEY_ORBITAL = "pref_orbital"
    private const val KEY_HALO = "pref_halo"
    private const val KEY_PULSE = "pref_pulse"
    private const val KEY_FLASH = "pref_flash"
    private const val KEY_GLYPH_OPACITY = "pref_glyph_opacity"
    private const val KEY_GLYPH_SPEED = "pref_glyph_speed"
    private const val KEY_GLYPH_DENSITY = "pref_glyph_density"
    private const val KEY_GLYPH_SIDE = "pref_glyph_side"  // -1 off, 0 izq, 1 der
    private const val KEY_FOG = "pref_fog"
    private const val KEY_TOUCH = "pref_touch"

    fun getMode(ctx: Context): Mode {
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        return when (prefs.getString(KEY_MODE, "MEDIUM")) {
            "LOW" -> Mode.LOW
            "ULTRA" -> Mode.ULTRA
            else -> Mode.MEDIUM
        }
    }

    fun setMode(ctx: Context, mode: Mode) {
        PreferenceManager.getDefaultSharedPreferences(ctx).edit()
            .putString(KEY_MODE, mode.name).apply()
    }

    /**
     * Construye el perfil efectivo: arranca del perfil base del modo y
     * superpone overrides del usuario (si existen).
     */
    fun resolveProfile(ctx: Context): Profile {
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        val base = when (getMode(ctx)) {
            Mode.LOW -> LOW
            Mode.ULTRA -> ULTRA
            else -> MEDIUM
        }
        return base.copy(
            targetFps = prefs.getInt(KEY_FPS, base.targetFps),
            particleCount = prefs.getInt(KEY_PARTICLES, base.particleCount),
            orbitalSpeed = prefs.getFloat(KEY_ORBITAL, base.orbitalSpeed),
            haloIntensity = prefs.getFloat(KEY_HALO, base.haloIntensity),
            pulseIntensity = prefs.getFloat(KEY_PULSE, base.pulseIntensity),
            flashIntensity = prefs.getFloat(KEY_FLASH, base.flashIntensity),
            glyphOpacity = prefs.getFloat(KEY_GLYPH_OPACITY, base.glyphOpacity),
            glyphSpeed = prefs.getFloat(KEY_GLYPH_SPEED, base.glyphSpeed),
            glyphDensity = prefs.getFloat(KEY_GLYPH_DENSITY, base.glyphDensity),
            glyphSide = prefs.getInt(KEY_GLYPH_SIDE, base.glyphSide).coerceIn(-1, 1),
            glyphEnabled = base.glyphEnabled && prefs.getInt(KEY_GLYPH_SIDE, base.glyphSide) >= 0,
            fogIntensity = prefs.getFloat(KEY_FOG, base.fogIntensity),
            touchSensitivity = prefs.getFloat(KEY_TOUCH, base.touchSensitivity)
        )
    }

    fun clearOverrides(ctx: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        prefs.edit().clear().apply()
    }

    fun savePref(ctx: Context, key: String, value: Any) {
        val edit = PreferenceManager.getDefaultSharedPreferences(ctx).edit()
        when (value) {
            is Int -> edit.putInt(key, value)
            is Float -> edit.putFloat(key, value)
            is Boolean -> edit.putBoolean(key, value)
            is String -> edit.putString(key, value)
        }
        edit.apply()
    }

    object Keys {
        const val FPS = KEY_FPS
        const val PARTICLES = KEY_PARTICLES
        const val ORBITAL = KEY_ORBITAL
        const val HALO = KEY_HALO
        const val PULSE = KEY_PULSE
        const val FLASH = KEY_FLASH
        const val GLYPH_OPACITY = KEY_GLYPH_OPACITY
        const val GLYPH_SPEED = KEY_GLYPH_SPEED
        const val GLYPH_DENSITY = KEY_GLYPH_DENSITY
        const val GLYPH_SIDE = KEY_GLYPH_SIDE
        const val FOG = KEY_FOG
        const val TOUCH = KEY_TOUCH
    }
}
