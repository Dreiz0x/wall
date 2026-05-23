package com.galancore.livewallpaper

/**
 * Particle: estructura plana de una partícula orbital.
 *
 * Trabajamos con SoA (Struct-of-Arrays) en ParticleSystem para máximo
 * rendimiento (evita boxing y mejora caché). Esta clase es solo para
 * documentación y debugging; los arrays reales viven en ParticleSystem.
 *
 * Cada partícula orbita alrededor del centro del núcleo con:
 *  - radio (rx, ry) distintos -> órbitas elípticas
 *  - velocidad angular omega
 *  - fase inicial
 *  - capa (0..3): cerca, media, lejos, polvo
 *  - tamaño en px
 *  - alpha base
 *  - color (verde-blanco-plata-grafito)
 */
data class Particle(
    var rx: Float,
    var ry: Float,
    var omega: Float,
    var phase: Float,
    var layer: Int,
    var size: Float,
    var alpha: Float,
    var r: Float,
    var g: Float,
    var b: Float
)
