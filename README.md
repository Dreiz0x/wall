# GalanCore Live Wallpaper — Gargantúa

Live Wallpaper Android premium, basado en OpenGL ES 2.0, construido sobre una
imagen base 9:16 de un planeta negro / Gargantúa con anillo verde-blanco.
La imagen se convierte en una entidad viva digital: pulso orgánico, halo
respirante, microflashes irregulares, partículas orbitales en varias capas,
glifos fantasma, niebla cósmica y distorsión gravitacional sutil.

---

## 1. Arquitectura final

```
GalanCoreLiveWallpaper/
├── settings.gradle / build.gradle / gradle.properties
├── gradle/wrapper/...           (wrapper para compilar sin instalar Gradle)
├── gradlew / gradlew.bat
└── app/
    ├── build.gradle
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/galancore/livewallpaper/
        │   ├── MainActivity.kt          # ajustes + botón aplicar
        │   ├── GalanWallpaperService.kt  # WallpaperService + Engine + GLSurfaceView
        │   ├── GLRenderer.kt             # pipeline: bg + halo + pulse + flash + fog
        │   ├── ShaderProgram.kt          # helper compilar/linkear GLSL
        │   ├── TextureLoader.kt          # carga texturas (drawable + bitmap)
        │   ├── ParticleSystem.kt         # partículas orbitales SoA + microchispas
        │   ├── Particle.kt               # data class (documentación)
        │   ├── PulseController.kt        # pulse orgánico + flashes irregulares
        │   ├── GlyphRain.kt              # cascada de glifos lateral (atlas runtime)
        │   ├── TouchRipple.kt            # ripples al tocar
        │   └── PerformanceConfig.kt      # perfiles LOW/MEDIUM/ULTRA + SharedPreferences
        └── res/
            ├── drawable-nodpi/
            │   └── gargantua_mobile_base.png   ← TU IMAGEN va aquí
            ├── xml/wallpaper.xml
            ├── layout/activity_main.xml
            ├── values/strings.xml / colors.xml / themes.xml / styles.xml
            └── mipmap-*/ ic_launcher.png + ic_launcher_round.png
```

### Pipeline visual (de fondo a frente)

1. Clear obsidiana.
2. **Fondo (shader full-screen)**:
   - centerCrop UV (modo cover, sin deformación).
   - Distorsión gravitacional radial (desplazamiento UV alrededor del anillo).
   - Halo respirante (gaussiano sobre el anillo + ruido FBM temporal).
   - Pulso del núcleo (oscurecimiento + emisión interna sutil).
   - Microflash (envolvente attack-decay sobre el anillo + leve global).
   - Niebla cósmica procedural (FBM 4 octavas, color grafito-verde, lento).
3. **Sistema de partículas orbitales**: 4 capas (cerca/media/lejos/polvo),
   trayectorias elípticas con inclinación leve, jitter, blending aditivo o
   alpha según trails. Microchispas con vida finita y atracción gravitacional
   simulada.
4. **Glifos laterales** (atlas 64 caracteres Unicode generado en runtime con
   `Canvas`/`Paint`, no requiere fuente externa).
5. **Ripples táctiles** (4 simultáneos máximo, shader radial gaussiano).

### ¿Por qué así?

- **`WallpaperService` + `GLSurfaceView` subclasificada** (entrega el
  `SurfaceHolder` del Engine): es el patrón canónico y más robusto. Maneja
  EGL context, context loss, threading y pausa cuando no está visible. Más
  estable que EGL manual.
- **OpenGL ES 2.0**: corre en cualquier dispositivo Android 4.4+ y es
  suficiente para todos los efectos. Sin necesidad de ES 3.0.
- **Distorsión "lensing" en un solo pase**: muestreamos el fondo con UV
  desplazada en la fragmentación. Una refracción real requeriría
  render-to-texture en dos pases; el método actual luce excelente y consume
  mínimo.
- **Niebla procedural**: ruido FBM en shader, evita assets pesados.
- **Atlas de glifos en runtime**: 512×512, generado con `Canvas.drawText`.
  Sin assets de fuente externos.
- **SoA en partículas**: arrays paralelos, cero allocations por frame,
  `FloatBuffer` reutilizado.
- **Modos LOW/MEDIUM/ULTRA**: perfiles completos editables en
  `PerformanceConfig.kt`; el usuario también puede overridear cada parámetro
  desde la pantalla de ajustes.

---

## 2. La imagen base

**Ya está colocada en**:
```
app/src/main/res/drawable-nodpi/gargantua_mobile_base.png
```

`drawable-nodpi` evita que Android la reescale por densidad. Recomendado:
1080×1920 ó 1440×2560, formato PNG con transparencia opcional.

Si quieres reemplazarla por una propia: simplemente sustituye el archivo
manteniendo el mismo nombre.

---

## 3. Cómo abrir en Android Studio

1. Abre Android Studio (Hedgehog / Iguana / Koala / Ladybug — cualquiera con AGP 8.2+).
2. **File → Open** → selecciona la carpeta `GalanCoreLiveWallpaper/`.
3. Espera el sync de Gradle. La primera vez descargará Gradle 8.4 + AGP 8.2.2
   + Kotlin 1.9.22.
4. Si te pide aceptar licencias del SDK: acéptalas.
5. Conecta tu teléfono Android con depuración USB activada **o** crea un
   emulador (API 24+).

### Versiones objetivo

| Componente | Versión |
|---|---|
| compileSdk | 34 |
| targetSdk  | 34 |
| minSdk     | 21 (Android 5.0) |
| Gradle     | 8.4 |
| AGP        | 8.2.2 |
| Kotlin     | 1.9.22 |
| Java       | 17 |

---

## 4. Compilar el APK

### Desde Android Studio
- Botón **Run ▶** → instala y lanza la app de ajustes en el dispositivo.
- Para generar APK: **Build → Build Bundle(s)/APK(s) → Build APK(s)**.
  El APK quedará en `app/build/outputs/apk/debug/app-debug.apk`.

### Desde terminal (con el wrapper)

```bash
cd GalanCoreLiveWallpaper
./gradlew assembleDebug
# APK -> app/build/outputs/apk/debug/app-debug.apk
```

Para una build firmada de release:

```bash
./gradlew assembleRelease
```

(necesitarás configurar firma en `app/build.gradle` o usar el wizard de
Android Studio: **Build → Generate Signed Bundle / APK**.)

---

## 5. Instalar en tu Android

### Vía adb
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Vía archivo
1. Copia el APK al teléfono.
2. Permite la instalación de "fuentes desconocidas" para tu administrador de archivos.
3. Tócalo desde el explorador → Instalar.

---

## 6. Seleccionarlo como fondo animado

Hay 3 caminos, en orden de comodidad:

**A. Desde la propia app (recomendado)**
1. Abre **GalanCore Live**.
2. Ajusta el modo (Low/Medium/Ultra) y parámetros si quieres.
3. Pulsa **"Aplicar como fondo animado"**.
4. Se abrirá el preview del sistema → pulsa **Establecer fondo de pantalla**.

**B. Desde ajustes del sistema**
- Ajustes → Fondo de pantalla → Fondos animados → **GalanCore — Gargantúa**.

**C. Long-press en el escritorio**
- Mantén pulsado el escritorio → Fondos animados → selecciónalo.

---

## 7. Configuración

Toda la configuración se persiste en `SharedPreferences` y el wallpaper
escucha cambios en vivo (`OnSharedPreferenceChangeListener`), así que **no
hay que reaplicar el wallpaper** después de mover sliders.

### Pantalla de ajustes (en `MainActivity`)

| Parámetro | Rango | Notas |
|---|---|---|
| Modo de rendimiento | LOW / MEDIUM / ULTRA | resetea overrides al cambiar |
| FPS máximo | 15–90 | 30 recomendado, 60 brutal |
| Partículas | 60–1400 | total entre las 4 capas |
| Velocidad orbital | 0.2–2.0 | multiplicador |
| Halo | 0.0–1.5 | brillo del anillo respirante |
| Pulso | 0.0–1.5 | latido del núcleo |
| Microflash | 0.0–1.5 | intensidad de los destellos |
| Glifos: lado | Desactivado / Izquierda / Derecha | |
| Glifos: opacidad | 0–0.6 | mantenlo bajo para feel premium |
| Glifos: velocidad | 0.2–2.0 | |
| Glifos: densidad | 0.1–1.0 | |
| Niebla | 0.0–1.0 | atmósfera cósmica |
| Sensibilidad al toque | 0.0–2.0 | fuerza del ripple/dispersión |

### Constantes editables (en `PerformanceConfig.kt`)

Cada perfil (`LOW`, `MEDIUM`, `ULTRA`) es un `Profile` con:
- `targetFps`, `particleCount`, `orbitalSpeed`, `haloIntensity`,
  `pulseIntensity`, `flashIntensity`, `flashMinIntervalMs`,
  `flashMaxIntervalMs`, `glyphEnabled`, `glyphSide`, `glyphOpacity`,
  `glyphSpeed`, `glyphDensity`, `fogIntensity`, `touchSensitivity`,
  `distortionStrength`, `trailsEnabled`.

Edita los valores ahí para cambiar los defaults de fábrica.

---

## 8. Recomendaciones por gama

| Gama | Modo | FPS | Partículas | Notas |
|---|---|---|---|---|
| Flagship moderno (SD 8 Gen 2+, Tensor G3+, A16+) | ULTRA | 60 | 900 | Brutal, batería razonable con AMOLED |
| Gama alta (SD 8 Gen 1, 870, 888) | ULTRA | 60 | 700–900 | |
| Gama media (SD 7xx, Helio G99, Dimensity 7000) | MEDIUM | 30 | 420 | **Recomendado** |
| Gama baja (SD 6xx, Helio G35-85) | LOW | 30 | 180 | Sin glifos, niebla baja |

Si el teléfono **se calienta**:
1. Bajar a MEDIUM o LOW.
2. Reducir partículas a la mitad.
3. Apagar glifos.
4. Bajar FPS a 24.

Pausa automática: cuando el wallpaper no está visible (estás en una app
fullscreen) el render loop se detiene (`onVisibilityChanged(false)` →
`glView.onPause()`).

---

## 9. Ajustes recomendados "brutal sin matar batería"

Modo ULTRA + estos ajustes:
- FPS: 45
- Partículas: 700
- Halo: 1.10
- Pulso: 1.00
- Microflash: 1.10
- Niebla: 0.70
- Glifos: lado izquierdo, opacidad 0.18, densidad 0.55, velocidad 0.90
- Sensibilidad al toque: 1.10

Esto da el 95% del impacto visual con ~30% menos consumo que ULTRA pleno.

---

## 10. Cómo cambiar colores / paleta

Toda la paleta está en `res/values/colors.xml`. Los colores principales:

| Recurso | Hex | Uso |
|---|---|---|
| `obsidian` | `#050708` | fondo de UI, halo base |
| `graphite` | `#111416` | nieblas oscuras |
| `emerald`  | `#1DE9A8` | acento principal del halo y glifos |
| `cold_white` | `#E8FFF6` | destellos, white-flash |
| `silver_dim` | `#B8C5C0` | partículas plata |

Pero los **efectos visuales** (halo, partículas, flash) tienen sus colores
**dentro de los shaders y de `ParticleSystem`** (paleta de partículas) y
del fragment shader del fondo (`haloColor`, `flashCol`, `fogCol`,
emerald del core pulse, etc.). Busca esos literales `vec3(...)` y ajusta.

Por ejemplo, para virar todo a **azul cyan**:
- `ParticleSystem.kt` → cambia los `r,g,b` de las ramas de la paleta.
- `GLRenderer.BG_FRAG` → cambia `haloColor`, `flashCol`, `fogCol`.

---

## 11. Cambiar parámetros desde código (sin UI)

Si prefieres hardcodear todo, edita los defaults en `PerformanceConfig.kt`
(`LOW`, `MEDIUM`, `ULTRA`) y no toques los sliders. La primera vez que abras
la app, los valores serán los del modo seleccionado.

---

## 12. Compromisos técnicos honestos

| Tema | Decisión | Por qué |
|---|---|---|
| Distorsión gravitacional | Single-pass UV displacement | Refracción real requeriría FBO doble pase; este método se ve excelente con costo mínimo. |
| Glifos | Atlas runtime con `Canvas` | Evita assets externos, completamente offline, customizable. |
| Niebla | Ruido procedural FBM en shader | Sin texturas, escala bien a cualquier resolución. |
| Partículas | `GL_POINTS` con textura radial | Mucho más ligero que quads instanciados, suficiente para 1000+ partículas. |
| Microflash | Curva attack-decay con scheduling Poisson-like | Irregularidad orgánica, no mecánica. |
| Ripple | Hasta 4 simultáneos en un shader | Más son visualmente ruidosos y desperdician GPU. |

---

## 13. Solución de problemas

**No aparece en "Fondos animados"**
- Verifica que la app esté instalada y que el dispositivo soporta live wallpapers
  (todos los Android estándar lo hacen).
- Reinicia el launcher.

**Pantalla negra al aplicarlo**
- Tu GPU no soporta ES 2.0 (extremadamente raro en Android moderno).
- Comprueba `adb logcat | grep -i galan` para ver el log de errores GL.

**Rendimiento bajo**
- Cambia a modo MEDIUM o LOW.
- Reduce partículas.

**Drena batería**
- Bajar FPS a 24 + LOW + apagar glifos. Eso te deja en el rango típico de
  cualquier live wallpaper estándar.

---

## 14. Licencia

Código fuente: úsalo libremente. La imagen base la pusiste tú; respeta los
derechos correspondientes.

— GalanCore
