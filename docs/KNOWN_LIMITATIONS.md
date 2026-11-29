# ⚠️ LIMITACIONES TÉCNICAS Y HONESTAS

**Proyecto:** AuraLine  
**Idioma:** Español  

---

## 1. Límites del procesamiento Android

1. **No es un ecualizador universal del sistema:** `AuraLineEngine` crea `DynamicsProcessing` en la sesión global 0 y en sesiones concretas que anuncian los reproductores. Android y las capas del fabricante pueden impedir que el efecto global modifique otras apps; no todos los reproductores anuncian una sesión compatible.
2. **Control no significa reproducción confirmada:** `hasControl()` confirma control del efecto, no que la sesión corresponda al audio que se oye. El estado del motor deja `processingConfirmed=false` cuando Android no expone ese vínculo.
3. **Captura de reproducción:** `CaptureAudioService` usa `AudioPlaybackCapture` solo después del consentimiento de `MediaProjection`. Apps con DRM o `allowAudioPlaybackCapture=false` pueden excluir su audio.
4. **Curva del PreEq:** `DynamicsProcessing.EqBand.cutoffFrequency` es el extremo superior del intervalo. El motor muestrea la curva objetivo en una rejilla interna densa; el resultado es una aproximación por bandas, no un biquad paramétrico continuo.
5. **Compatibilidad de densidad:** el Samsung `SM-G998U1` con Android 15 aceptó 24, 32, 48 y 64 bandas con el efecto habilitado y controlado. Otros dispositivos se prueban con densidades descendentes hasta 20.
6. **Identificación de salida:** Android 13+ puede informar la ruta multimedia mediante `getAudioDevicesForAttributes`; en versiones anteriores (o si no hay resultado) se estima entre los dispositivos conectados. Esa estimación puede diferir de la ruta real y nunca se presenta como confirmación de Oboe.

---

## 2. Ruta nativa C++/Oboe

1. `NativeEngine` carga `libauralinedsp`, compilada desde `dsp_engine.cpp`; el FFI Rust no está conectado al camino Android.
2. El callback procesa el generador interno o muestras que llegan a `writeInputPcm`. Si no hay generador ni PCM, emite silencio; abrir Oboe por sí solo no inserta el DSP en la mezcla de otras aplicaciones.
3. `CaptureAudioService` es una ruta explícita y separada: captura con `MediaProjection`, entrega PCM al motor y reproduce por la salida nativa. No está garantizada para apps protegidas ni equivale al efecto por sesión.
4. `NativeEngineBridge` también sincroniza parámetros y telemetría. La ruta nativa no debe confundirse con la cadena `DynamicsProcessing` del framework.

---

## 3. Verificación disponible

1. `:core:domain:testDebugUnitTest`, `:core:audio:testDebugUnitTest`, `:core:data:testDebugUnitTest` y `:core:ui:testDebugUnitTest` pasan.
2. `:app:assembleDebug` compila Kotlin y el DSP C++ para `arm64-v8a`, `armeabi-v7a`, `x86` y `x86_64`.
3. `dynamicsProcessingBandCapacityIsMeasuredOnDevice` pasó en `SM-G998U1` (Android 15) y comprueba los conteos 24/32/48/64 con `hasControl()`.
4. La comprobación de densidad solo valida capacidad/control del efecto; no demuestra que cualquier reproductor externo esté siendo procesado.

---

## 4. Validación pendiente

1. No se ha comprobado el procesamiento de todas las apps ni de todas las rutas de salida; el soporte depende del reproductor, el fabricante y la sesión disponible.
2. Quedan pendientes mediciones repetibles de respuesta acústica y pruebas en otros teléfonos, auriculares Bluetooth, USB DAC y cambios de frecuencia de muestreo.
3. La prueba con micrófono del teléfono tiene deriva y respuesta acústica propias; sus dB no sustituyen un loopback o analizador calibrado.

---

## 5. Entorno validado

- Windows 11, Microsoft JDK 17.0.21 y Gradle 8.10.
- Samsung `SM-G998U1`, Android 15.
- El APK Debug y las pruebas mencionadas se ejecutaron en este entorno; no se validó una ruta de audio global en un reproductor externo.
