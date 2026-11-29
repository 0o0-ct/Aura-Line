# MOTOR DE AUDIO DSP: IMPLEMENTACIÓN Y LÍMITES
**AuraLine — arquitectura verificada en código y en el Samsung SM-G998U1**

---

## 1. Rutas de procesamiento

La ruta normal del repositorio es `AudioRepositoryImpl → AuraLineEngine → DynamicsProcessing`.
El motor crea un efecto global (sesión 0) y puede crear efectos asociados a una sesión concreta
cuando un reproductor envía `ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION`. El broadcast identifica
un ID de sesión; por sí solo no demuestra que esa aplicación esté reproduciendo audio ni que el
efecto procese su mezcla. En Samsung, crear o habilitar el efecto global tampoco garantiza que
modifique el audio de otras aplicaciones.

Existe además una ruta nativa independiente: `NativeEngineBridge` sincroniza parámetros con
`libauralinedsp`/Oboe, y `CaptureAudioService` puede capturar audio con `MediaProjection` y enviar
PCM al motor nativo después del consentimiento del usuario. No es una inserción universal en la
mezcla del sistema. Sin PCM capturado o generador activo, el callback nativo emite silencio.
El puente nativo y el motor de sesiones no son una selección automática de backend equivalente.

La salida usada para el perfil se resuelve sin abrir streams ni solicitar permisos: Oboe tiene
prioridad cuando confirma el ID del stream; en Android 13 o posterior se consulta
`AudioManager.getAudioDevicesForAttributes` con uso multimedia y contenido musical; si no hay
resultado se usa una selección conectada del usuario y, como último recurso, una estimación por
prioridad Bluetooth > USB > cable > altavoz integrado. La estimación excluye el auricular interno
y evita Bluetooth SCO mientras haya otra salida. `EngineStatus.outputRouteSource` distingue estas
fuentes; solo `CONFIRMADA_OBOE` pone `outputRouteConfirmed=true`.

Los perfiles por tipo solo aplican HPF/corte de sub como sugerencia inicial al clasificar una salida
y cuando `profilesByOutput` está activo. El tipo `UNKNOWN` no cambia los controles `filters` ni
`tone`; headroom y techo del limitador se mantienen como protecciones separadas.

```
                          ┌───────────────────────────────────────────────┐
                          │   UI / AuraLineViewModel / EqualizerState     │
                          └──────────────────────┬────────────────────────┘
                                                 │
                                     Parámetros DSP sincronizados
                                                 │
                        ┌────────────────────────┴────────────────────────┐
                        ▼                                                 ▼
        ┌───────────────────────────────┐                 ┌───────────────────────────────┐
        │   RUTA DE SESIÓN             │                 │   RUTA NATIVA OPCIONAL       │
        │   AuraLineEngine              │                 │   NativeEngine / Oboe         │
        │   DynamicsProcessing          │                 │   MediaProjection + PCM       │
        ├───────────────────────────────┤                 ├───────────────────────────────┤
        │ • Sesión 0 y sesiones cuyo   │                 │ • Solo procesa PCM que recibe │
        │   ID anuncia el reproductor. │                 │ • Captura requiere permiso   │
        │ • PreEq, MBC y limitador.    │                 │   explícito de MediaProjection│
        │ • `hasControl()` no prueba  │                 │ • Generador interno para     │
        │   que procese una reproducción│                │   diagnóstico                 │
        └───────────────┬───────────────┘                 └───────────────┬───────────────┘
                        │                                                 │
                        ▼                                                 ▼
        ┌─────────────────────────────────────────────────────────────────────────────────┐
        │   Android decide la mezcla/salida; AuraLine no confirma una ruta global        │
        └─────────────────────────────────────────────────────────────────────────────────┘
```

---

## 2. Cadena framework y curva compartida

```
[ Sesión de audio Android ]
              │
              ▼
     [ Ganancia de entrada + headroom ]
              │
              ▼
     [ PreEq DynamicsProcessing ]
       64 bandas internas en SM-G998U1
       fallback adaptativo en otros dispositivos
              │
              ▼
     [ MBC de 3 bandas + limitador Android ]
              │
              ▼
     [ Salida gestionada por Android ]

Reverb y Virtualizer se aplican como efectos separados cuando la sesión y el dispositivo los
admiten. El modo de captura nativa tiene su propia cadena y solo recibe el audio que captura.
```

---

## 3. Tabla de Diagnóstico Técnico

| Área | Comportamiento implementado y comprobado |
| :--- | :--- |
| **Bandas Android** | La API define `cutoffFrequency` como el extremo superior de la banda; el intervalo usa el corte anterior. El motor calcula límites geométricos y muestrea la curva compartida en el centro de cada intervalo. |
| **Densidad** | Se prueban 64, 48, 32, 25, 24 y 20 bandas en orden descendente. En el Samsung SM-G998U1, Android 15 aceptó 24/32/48/64 con el efecto habilitado y controlado; la app usa 64. |
| **Curva** | `FrequencyResponse.curveGainDb` es la fuente común de la vista, el headroom y la rejilla PreEq. Las 25 bandas visibles siguen siendo independientes de las bandas internas. |
| **Captura nativa** | `CaptureAudioService` requiere consentimiento de `MediaProjection`; no reemplaza ni demuestra el procesamiento de una reproducción externa. |
| **Estado de sesión** | `hasControl()` demuestra control del efecto, no que un reproductor esté reproduciendo por esa sesión. La app no afirma esa confirmación cuando Android no expone el vínculo. |
| **Ruta de salida** | Oboe confirma únicamente su propio stream. Para la salida multimedia se consulta Android 13+; si esa consulta no está disponible, la ruta se estima por prioridad y se etiqueta como preferencia estimada. |

---

## 4. Modelo matemático y alcance

La curva objetivo se calcula una sola vez en `FrequencyResponse.curveGainDb`: suma filtros peaking,
filtros auxiliares y tono. `AuraLineEngine` toma muestras de esa respuesta en centros geométricos
para alimentar `DynamicsProcessing`; la gráfica usa la misma función. La rejilla de Android es una
aproximación por intervalos finitos, por lo que no equivale a un biquad paramétrico exacto en cada
frecuencia intermedia.

### 4.1. Curva objetivo Peaking (RBJ Audio EQ Cookbook)
Para cada banda con frecuencia central $f_0$, ganancia $G$ en dB y factor de calidad $Q$:
$$A = 10^{\frac{G}{40}}$$
$$\omega_0 = 2\pi \frac{f_0}{f_s}, \quad \alpha = \frac{\sin(\omega_0)}{2Q}$$
Coeficientes de la función de transferencia $H(z) = \frac{b_0 + b_1 z^{-1} + b_2 z^{-2}}{a_0 + a_1 z^{-1} + a_2 z^{-2}}$:
$$b_0 = 1 + \alpha A, \quad b_1 = -2\cos(\omega_0), \quad b_2 = 1 - \alpha A$$
$$a_0 = 1 + \frac{\alpha}{A}, \quad a_1 = -2\cos(\omega_0), \quad a_2 = 1 - \frac{\alpha}{A}$$
Normalizando dividiendo entre $a_0$:
$$y[n] = \frac{b_0}{a_0}x[n] + \frac{b_1}{a_0}x[n-1] + \frac{b_2}{a_0}x[n-2] - \frac{a_1}{a_0}y[n-1] - \frac{a_2}{a_0}y[n-2]$$

### 4.2. Crossovers LR4 del motor nativo opcional
Un filtro LR4 se compone de dos filtros Butterworth de 2.º orden en cascada:
$$H_{LR4\_LP}(s) = \left( \frac{\omega_c^2}{s^2 + \sqrt{2}\omega_c s + \omega_c^2} \right)^2$$
$$H_{LR4\_HP}(s) = \left( \frac{s^2}{s^2 + \sqrt{2}\omega_c s + \omega_c^2} \right)^2$$
Propiedad crítica:
$$|H_{LR4\_LP}(j\omega) + H_{LR4\_HP}(j\omega)|^2 = 1 \quad \forall \omega$$
La suma en magnitud es estrictamente plana (0 dB en la frecuencia de cruce), y la diferencia de fase relativa entre ambas ramas es exactamente $360^\circ$ ($0^\circ$ módulo $2\pi$), eliminando cancelaciones de fase al recombinar el espectro.

### 4.3. Procesamiento Mid/Side del motor nativo opcional
Transformación a dominio suma/diferencia:
$$M = \frac{L + R}{2}, \quad S = \frac{L - R}{2}$$
Para evitar pérdida de potencia en graves y garantizar compatibilidad mono, el componente Side ($S$) se filtra con un paso-altos a 120 Hz ($S_{filtrado} = HPF_{120}(S)$), de modo que por debajo de 120 Hz la señal sea estrictamente monofónica (en fase).
La ampliación se aplica como:
$$S_{mod} = S_{filtrado} \times \text{Width}$$
Reconstrucción a estéreo L/R:
$$L_{out} = M + S_{mod}, \quad R_{out} = M - S_{mod}$$
