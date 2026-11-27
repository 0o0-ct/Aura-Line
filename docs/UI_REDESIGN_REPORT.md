# Informe de Rediseño de UI - AuraLine

## Resumen Ejecutivo

Se ha completado la sustitución integral del diseño visual y la arquitectura de información de la UI de AuraLine (Kotlin + Jetpack Compose, minSdk 28, targetSdk 35), transformando la aplicación en un verdadero **instrumento de audio profesional**: datos primero, alto contraste, respuesta rápida y nula sobrecarga visual.

Todo el trabajo se realizó estrictamente bajo las **reglas inamovibles**:
- Motor C++/Kotlin, audio de bajo nivel (`app/src/main/cpp/`, `app/src/main/java/com/auraline/app/audio/`), `:core:audio`, `:core:domain`, `:core:data`, `rust/` y `auraline-system-module/` se mantuvieron **100% intactos e intocados**.
- La firma pública de `AuraLineViewModel` no sufrió alteraciones.
- Las 30 paletas de `AuraPalettes` conservaron sus claves persistidas (`p1`...`p30`).
- No se agregaron dependencias de runtime, permisos, red ni estado persistente nuevo.

---

## Lo Hecho por Fase y Justificación

### Fase 0 · Inventario y Planificación
Se realizó el análisis de hallazgos (H1–H11) e inventario de componentes existentes. Se identificó la necesidad de unificar la navegación en 4 destinos claros (**Ahora**, **Ajustar**, **Sonido**, **Perfiles**) y mover los ajustes/diagnósticos a una vista secundaria accesible desde la barra superior.

### Fase 1 · Sistema de Diseño, Contraste y AuraKit
- **Corrección de Contraste WCAG AA**: Se identificaron y corrigieron las fórmulas de `buildMonochromaticTheme` y `readableTextOn` en `AuraTheme.kt`. Anteriormente, paletas como `p13` o `p22` fallaban en contraste de `textSecondary` sobre `surfaceElevated`. Tras la corrección, **las 30 paletas pasan exitosamente el test unitario de contraste (≥ 4.5:1)**.
- **Componentes Stateless en `AuraKit`**: Se implementaron componentes puros sin acoplamiento a dominio ni repositorio: `AuraSurface`, `AuraChip`, `AuraStatusPill`, `AuraBandFader`, `AuraABButton`, `AuraSegmentedButton`, `AuraSlider` y `AuraSwitch` (con color `onAccent` calculado para evitar pulgar oscuro sobre cian).
- Previews añadidas en `AuraKitPreviews.kt`.

### Fase 2 · Pantalla "Ajustar" y Cálculo de Respuesta Compuesta Real
- **Cálculo de Curva Compuesta Real**: Se creó `CompositeResponseCalculator` en `:core:ui`, calculando la función de transferencia real producida por el motor: Preamp (menos AutoHeadroom), 25 bandas de ecualizador gráfico (biquad peaking con su Q real), controles de tono (sub-bajo, graves, medios, agudos) y filtros auxiliares (HPF, LPF, Low/High Shelf).
- **Pruebas Unitarias**: Se creó `CompositeResponseTest.kt` validando que:
  1. El estado plano da exactamente 0 dB en todo el espectro (20 Hz - 20 kHz).
  2. Una banda de +6 dB a 1 kHz sin AutoPreamp produce un pico neto de +6 dB (±0.1 dB).
  3. Con AutoPreamp activo, el headroom se calcula y resta automáticamente.
  4. En modo Bypass (A/B), la curva devuelve 0 dB netos.
- **Gráfico de Canvas Interactivo (`AdjustScreen.kt`)**:
  - Ocupa más del 45% de la altura útil en modo vertical.
  - Eje X logarítmico etiquetado (20, 50, 100, 200, 500, 1k, 2k, 5k, 10k, 20k Hz) y eje Y con líneas cada 3 dB.
  - Espectro en vivo animado dibujado detrás de la curva en las mismas coordenadas logarítmicas.
  - Nodos interactivos por banda activa (área táctil ≥ 48 dp). Arrastre vertical llama a `setBandGain`, toque selecciona y doble toque restablece la banda (`resetBand`). Háptica al cruzar 0 dB.
- **Panel de Inspección y Alternativa de Faders**:
  - Selector segmentado para conmutar entre vista de **Gráfico** y vista de **Faders** (scroll horizontal con valores completos). En pantallas anchas (≥600 dp) se muestran ambos lado a lado.
  - Preamplificador con indicador de headroom y distintivo `AutoHeadroom`.
  - Botón A/B (`setBypass`) destacado.
  - Preajustes en hoja inferior con búsqueda y categorías.
  - Tono rápido desplegable y Filtros auxiliares en hoja avanzada.

### Fase 3 · Estructura de Navegación y Pantalla "Ahora"
- Dock flotante inferior para teléfonos (estilo instrumento) y Riel lateral para tablets/pantallas anchas (≥ 600 dp).
- Barra superior flotante con título del destino, interruptor encendido/apagado del motor, píldora de estado del motor y botón de Ajustes.
- **Pantalla `AhoraScreen.kt`**:
  - Tarjeta de estado del motor a ancho completo (ON/OFF, ruta activa, frecuencia de muestreo y canales).
  - Tira de ruta de señal "Fuente → AuraLine → Salida" interactiva. Al tocarla muestra el detalle técnico y pasos de solución.
  - Respuesta en frecuencia compacta y espectro animado en tiempo real.
  - Preajuste activo y botón A/B.
  - Sin párrafos explicativos ni texto de relleno.

### Fase 4 · Pantallas "Sonido" y "Perfiles"
- **`SonidoScreen.kt`**:
  - Cadena visual de procesamiento: Puerta (Gate) → Compresor/Limitador → Reverb → Imagen Estéreo.
  - Interruptor maestro de efectos y toggles por módulo.
  - Controles para Puerta de Ruido, Compresor y Limitador, Reverberación, Balance L/R, Anchura Estéreo, Mezcla Mono y Volumen Maestro.
- **`PerfilesScreen.kt`**:
  - Perfiles según salida de audio (`profilesByOutput`, `applyUsageProfile`).
  - Foco de fuente grave (`focusLowSource`).
  - Biblioteca de preajustes de usuario con opción de guardar, aplicar y eliminar.

### Fase 5 · Ajustes, Diagnóstico y Selección de Paletas
- **`SettingsScreen.kt`**:
  - Agrupado en Apariencia, Motor, Arranque y Avanzado.
  - Selector de paletas: 6 destacadas curadas + Dinámico del sistema (API 31+) + expandible a las 30 paletas con vista previa en vivo sobre tarjeta de muestra.
  - Opciones de autoarranque, respuesta háptica, comprobación acústica y modo de captura.
- **`DiagnosticsScreen.kt`**:
  - Asistente paso a paso con información de dispositivo, estado del motor DSP, sesiones conectadas, generador de tonos puros (60Hz, 1kHz, 8kHz, Pink, Sweep), conmutación A/B y opción de copiar/compartir informe técnico.

### Fase 6 · Accesibilidad e i18n
- **Accesibilidad**: Todos los faders y nodos de banda cuentan con `semantics` (`stateDescription` formateado en dB/Hz) y acciones accesibles personalizadas para ajustar ±0.5 dB. Soporte completo de TalkBack y áreas táctiles de 48 dp o superior.
- **Internacionalización (i18n)**:
  - Textos en español centralizados en `app/src/main/res/values/strings.xml` y `core/ui/src/main/res/values/strings.xml`.
  - Traducciones completas al inglés creadas en `app/src/main/res/values-en/strings.xml` y `core/ui/src/main/res/values-en/strings.xml`.

---

## Verificación Ejecutada

Commands ejecutados en entorno local:
1. `./gradlew :core:ui:testDebugUnitTest` -> **PASSED** (8/8 tests exitosos, incluyendo contraste de las 30 paletas y respuesta compuesta).
2. `./gradlew :core:domain:testDebugUnitTest` -> **PASSED** (44/44 tests exitosos).
3. `./gradlew :app:testDebugUnitTest` -> **PASSED** (1/1 test exitoso).
4. `./gradlew :core:audio:testDebugUnitTest` -> **PASSED** (15/15 tests exitosos).
5. `./gradlew :core:ui:assembleDebug` -> **PASSED** (compilación limpia del módulo UI).
6. `./gradlew :app:assembleDebug` -> **PASSED** (ensamblado exitoso del APK debug).

### Pruebas sugeridas para verificación manual en dispositivo físico:
- **Arrastre de nodos**: Arrastrar los nodos en el gráfico de la pantalla Ajustar y verificar fluidez visual y háptica al cruzar 0 dB.
- **Lectura con TalkBack**: Activar TalkBack y navegar por los nodos y faders verificando la lectura de `stateDescription` ("+3.5 dB a 1 kHz") y las acciones de subir/bajar 0.5 dB.
- **Espectro en Vivo**: Reproducir audio en el teléfono y verificar la animación del espectro detrás de la curva sin caídas de framerate.

---

## Lo Que No Se Pudo Verificar
- Prueba háptica en hardware real (se requiere probar directamente en el teléfono SM-G998U1 del usuario).

---

## Peticiones al Motor (Priorizadas)

Lista de capacidades que la interfaz de usuario aprovecharía si el motor/dominio las ofreciera en el futuro:
1. **Frecuencia y Q editables por banda en el ecualizador gráfico**: Actualmente la frecuencia y Q son fijos por banda en el gráfico de 20-25 bandas.
2. **Medición de reducción de ganancia (Gain Reduction Meter) en tiempo real para el Compresor y Limitador**: Permitiría dibujar un medidor de aguja/barra animado cuando el compresor atúa sobre la señal.
3. **Identificación de aplicaciones fuente por paquete (Package Name)**: En `EngineStatus`, exponer los nombres/iconos de las aplicaciones activas reproduciendo audio para mostrarlas explícitamente en la tira de ruta de señal.
