# 🎛️ AuraLine - Equalizador de sesiones de audio para Android

**AuraLine** es una aplicación de ecualización y moldeado de sonido para Android (API 28+) que controla en tiempo real sus efectos de audio desde una interfaz táctil **Apple Neumorphism & Glassmorphism**. Android no garantiza que un efecto de sesión 0 procese todo el audio de otras aplicaciones; el soporte depende del reproductor, la sesión que expone y el fabricante.

La ruta framework usa `DynamicsProcessing` en la sesión global y en sesiones anunciadas por reproductores compatibles. El modo opcional de captura usa `MediaProjection` con consentimiento del usuario y no es una inserción universal de sistema. Una medición con micrófono es orientativa y no confirma por sí sola el procesamiento de una reproducción externa.

| Especificación | Detalle |
|---|---|
| **Versión** | 4.1.0 |
| **minSdk / targetSdk** | 28 / 35 (Android 9.0 – 15) |
| **Lenguaje** | Kotlin · Jetpack Compose |
| **Diseño** | Apple Neumorphism + Glassmorphism UI (30 paletas) |

Capturas en [`docs/capturas`](docs/capturas). APKs compilados en [`dist/`](dist/).

---

## ✨ Características Principales

### 🎚️ 1. Ventana de Ecualizador
- **Preamplificador Máster (Preamp)**: Control de ganancia de entrada encapsulado en cápsula flotante con ganancia precisa.
- **Ecualizador Gráfico de 20 a 25 Bandas**:
  - Los faders conservan sus centros; `DynamicsProcessing` recibe una rejilla interna más densa, con cortes geométricos calculados desde la misma curva de respuesta.
  - Deslizadores fader verticales táctiles con manejador en cápsula extruida e indicación de nivel con código de color.
- **Gráfica de Respuesta en Frecuencia**: Panel cóncavo en tiempo real con trazado de curva en cristal oscuro.
- **Analizador de Espectro en Tiempo Real (RTA)**: 25 barras de ancho uniforme con ranuras físicas de canal (*meter wells*), degradado luminoso Apple neón y picos LED reactivos.
- **Preajustes de Fábrica e Instrumento**: Plano, Voz, Bombo, Bajo eléctrico, Guitarras, Teclado, Batería, Metales, Platillos, más curvas Harman y JBL.
- **Selector de Ventana y Rango**: Vista de 8, 12 o todas las bandas; rangos conmutables de ±6 dB, ±12 dB y ±24 dB.

### 🎛️ 2. Ventana de Tono
- **Moldeado de 4 Regiones**: Sub-bajo (0–100 Hz), Graves, Medios y Agudos con deslizadores empotrados.
- **Frecuencias de Cruce Ajustables**: Personalización milimétrica de las frecuencias de corte entre bandas de tono.
- **Panel de Curva de Tono**: Previsualización instantánea en tiempo real de la respuesta de ecualización de tono.

### 🔘 3. Ventana de Efectos (Studio Rack)
- **Cadena de Módulos con Bypass**: Controles de EQ, dinámica y espacialidad; los efectos disponibles dependen del backend y de la sesión de audio.
- **Puerta de Ruido / Expansor**: Umbral y ratio ajustables para silenciar siseos de fondo y ruido ambiente.
- **Compresor Multibanda**: Umbral de compresión y recuperación transparente con visualización reactiva de reducción de ganancia (GR).
- **Limitador**: `DynamicsProcessing` usa el limitador del framework; el limitador True-Peak con lookahead pertenece al camino C++ nativo.
- **Reverberación y anchura**: Efectos de sesión cuando el dispositivo los admite; la reverb FDN y el procesamiento M/S corresponden al motor nativo.

### ⚙️ 4. Ajustes y Personalización
- **Barra de Navegación Flotante de Cápsula Única**: Dock flotante con elevación suave de 16 dp y eliminación total de capas dobles o bordes internos superpuestos.
- **30 Paletas de Color Monocromáticas**: Paletas de alto contraste calibradas con renderizado fiel garantizado en Android 12-15 sin distorsión de Material You dinámico.
- **Perfiles de Uso Automáticos**: Altavoz del móvil, auriculares con cable, auriculares Bluetooth (A2DP / LE Audio), altavoces externos y barras de sonido/5.1.
- **Diagnóstico acústico**: Emisión de tonos y medición por micrófono para estimar la respuesta del altavoz; no demuestra que una app externa esté siendo procesada.
- **Protección de Batería y Auto-arranque**: Configuración del servicio en primer plano y exención de optimización de batería en One UI / AOSP.

Para más detalles técnicos, consulta el [Informe Técnico de Transformación Integral](docs/AURALINE_TRANSFORMATION_REPORT.md).

### 🎻 5. Fuentes Graves Dedicadas
- **Cada banda grave tiene un instrumento dueño**: sub-bajo, bombo, bajo eléctrico, contrabajo, bajo fretless, guitarrón, tuba y sousafón, clarinete bajo y fagot, Minimoog y caja de ritmos 808.
- **Nombre del instrumento bajo el fader**: las diez bandas de graves (50 → 948 Hz) llevan el dueño de su rango, para saber qué estás moviendo.
- **Foco de un toque por fuente**: quince recetas (sub-bajo, 808, bombo, toms, tímpanos, taiko, synth, bajo, contrabajo,…) que se **suman** a tu curva actual sin borrarla. El botón alterna: un toque prepara la fuente, otro la retira.
- **Mapa de graves completo** dentro de la *Guía de frecuencias*, con los instrumentos que comparten banda y qué hacer con cada uno.

---

## 🏛️ Módulos del Proyecto

```
:app          UI Jetpack Compose, actividades, servicio en primer plano, receivers
:core:domain  Modelo de dominio (EqualizerState, EngineStatus, AppSettings) y contratos
:core:audio   AuraLineEngine: motor de audio, propietario único de DynamicsProcessing y Visualizer
:core:data    Persistencia (SharedPreferences + JSON), presets, perfiles, diagnóstico
:core:ui      Sistema de diseño (AuraTheme, faders, perillas neumórficas, barras de espectro, curvas)
```

---

## 🛠️ Arquitectura Técnica y Motor DSP

- **Motor de sesiones (`DynamicsProcessing`)**:
  - `AuraLineEngine` configura `PreEq`, MBC y limitador en la sesión 0 y en sesiones anunciadas por reproductores compatibles; `hasControl()` no prueba que una reproducción esté activa.
- **Captura opcional (`CaptureAudioService`)**:
  - Con consentimiento de `MediaProjection`, puede capturar usos permitidos y enviar PCM al motor nativo C++/Oboe. No procesa universalmente la mezcla del sistema.
- **Rejilla EQ**:
  - 25 faders visibles; hasta 64 intervalos internos en el Samsung `SM-G998U1` probado. En otros equipos el motor intenta densidades menores.
- **Analizador de Espectro (`AuraLineSpectrum`)**:
  - `Visualizer` en tiempo real con normalización por trama contra el pico y caída balística suave (decay 0.82), emitiendo una barra por cada una de las 25 bandas del ecualizador.
- **Servicio en Primer Plano (`AudioForegroundService`)**:
  - Mantiene el proceso y recibe broadcasts de sesiones; no captura por sí solo el audio de otras apps.

---

## 🚀 Tecnologías Utilizadas

- **Lenguajes**: Kotlin para app y framework; C++/JNI para el DSP nativo opcional.
- **UI Framework**: Jetpack Compose con renderizado directo en Canvas (`drawRoundRect`, `drawPath`, degradados verticales).
- **Estilo Visual**: Apple Neumorphism & Glassmorphism UI.
- **Arquitectura**: Clean Architecture modularizada.
- **Concurrencia**: Kotlin Coroutines & StateFlow reactivo.

---

## 💻 Compilación e Instalación

### Requisitos
- JDK 17 – 23
- Android SDK (API 28 mínimo, API 35 destino)

### Pasos
```bash
# Clonar el repositorio
git clone git@github.com:0o0-ct/Aura-Line.git

# Abrir el directorio del proyecto
cd Aura-Line

# Compilar e instalar APK de desarrollo en dispositivo conectado
./gradlew :app:installDebug

# Compilar APK de lanzamiento optimizado
./gradlew :app:assembleRelease
```
