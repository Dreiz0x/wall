package com.galancore.livewallpaper

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * PulseController
 *
 * Modela el "latido vivo" de Gargantúa:
 *  - pulse: variación lenta y orgánica (suma de senos + ruido suave).
 *  - flash: microdestellos breves, irregulares, programados en intervalos
 *           aleatorios entre flashMinIntervalMs y flashMaxIntervalMs.
 *           Cada flash tiene una envolvente attack-decay muy corta (<350ms).
 *
 * Salidas en [0..1] aprox, ya escaladas por intensidad del perfil.
 */
class PulseController(
    private var pulseIntensity: Float,
    private var flashIntensity: Float,
    private var flashMinMs: Long,
    private var flashMaxMs: Long
) {

    fun reconfigure(pulseI: Float, flashI: Float, minMs: Long, maxMs: Long) {
        pulseIntensity = pulseI
        flashIntensity = flashI
        flashMinMs = minMs
        flashMaxMs = maxMs
    }

    private var nextFlashAtMs: Long = -1L
    private var flashStartMs: Long = -1L
    private var flashDurationMs: Long = 0L
    private var flashPeakStrength: Float = 0f

    // ruido suave acumulado para que pulse no sea senoidal puro
    private var noisePhase = Random.nextFloat() * 100f

    /**
     * Devuelve el valor del pulso "respirante" en [0..pulseIntensity].
     * tNow en segundos (acumulado).
     */
    fun pulseValue(tNow: Float): Float {
        // Doble seno desfasado + leve ruido senoidal => respiración orgánica
        val s1 = 0.5f + 0.5f * sin(tNow * 0.45f)
        val s2 = 0.5f + 0.5f * sin(tNow * 0.17f + 1.7f)
        val s3 = 0.5f + 0.5f * cos(tNow * 0.083f + 0.3f)
        val base = (s1 * 0.55f + s2 * 0.30f + s3 * 0.15f)
        // suavizar curva (gamma)
        val curved = base * base * (3f - 2f * base) // smoothstep-like
        return curved * pulseIntensity
    }

    /**
     * Devuelve el valor del microflash en [0..flashIntensity].
     * Maneja el scheduling automático.
     *
     * tNowMs: tiempo absoluto en milisegundos (uptime).
     */
    fun flashValue(tNowMs: Long): Float {
        if (nextFlashAtMs < 0) {
            scheduleNext(tNowMs)
        }
        // Activar flash si llegó el momento
        if (flashStartMs < 0 && tNowMs >= nextFlashAtMs) {
            startFlash(tNowMs)
        }

        // Envolvente
        if (flashStartMs >= 0) {
            val elapsed = (tNowMs - flashStartMs).toFloat()
            if (elapsed > flashDurationMs) {
                flashStartMs = -1L
                scheduleNext(tNowMs)
                return 0f
            }
            val t = elapsed / flashDurationMs
            // Envolvente attack rápido + decay exponencial
            val env = if (t < 0.12f) {
                // attack: subir rápido
                (t / 0.12f)
            } else {
                // decay: exponencial
                exp(-(t - 0.12f) * 6.5f)
            }
            return (env * flashPeakStrength).coerceIn(0f, 1.5f)
        }
        return 0f
    }

    private fun scheduleNext(tNowMs: Long) {
        val span = (flashMaxMs - flashMinMs).coerceAtLeast(1L)
        nextFlashAtMs = tNowMs + flashMinMs + (Random.nextLong(span))
    }

    private fun startFlash(tNowMs: Long) {
        flashStartMs = tNowMs
        // Duración entre 110ms y 320ms
        flashDurationMs = 110L + Random.nextLong(210L)
        // Picos variables: a veces sutil, a veces brutal
        val variability = Random.nextFloat()
        flashPeakStrength = flashIntensity * (0.45f + variability * variability * 0.95f)
    }
}
