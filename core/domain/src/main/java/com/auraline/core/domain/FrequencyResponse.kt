package com.auraline.core.domain

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Curva objetivo estática compartida por la UI, el headroom y el PreEq de Android.
 *
 * El motor muestrea esta curva en el centro de una rejilla adaptativa de bandas;
 * el gráfico conserva la curva continua y el audio la aproxima por intervalos.
 * Incluye las bandas visibles, filtros auxiliares, tono, sub-bajo y bypass A/B.
 *
 * Los módulos dinámicos (compresor, puerta, limitador y reverb) dependen del
 * nivel de la señal, por lo que no tienen una respuesta en frecuencia estática
 * y no se dibujan como curva. La UI lo indica explícitamente.
 *
 * Los tests de `FrequencyResponseTest` protegen la curva y el muestreo compartidos.
 */
object FrequencyResponse {
    enum class ResponseModel {
        ANDROID_DYNAMICS_PROCESSING,
        NATIVE_BIQUAD
    }
    const val MIN_HZ: Float = 20f
    const val MAX_HZ: Float = 20_000f

    private const val TARGET_HEADROOM_DB = 6.0f
    private const val MAX_STATIC_HEADROOM_DB = 6.0f
    private const val MAX_BAND_GAIN_DB = 48f
    private const val BLUETOOTH_SAFE_BOOST_DB = 14f

    /** Un bin FFT a 48 kHz con bloque de 1024 mide ~47 Hz; bandas más finas se descartan. */
    private const val MIN_DSP_BAND_WIDTH_HZ = 48f

    /**
     * Ids que los controles rápidos de "Ajustar" gobiernan directamente.
     * Sus valores `subDb/bassDb/midDb/trebleDb` son la fuente de verdad: las bandas
     * paramétricas con estos ids solo aportan frecuencia/Q/tipo de filtro.
     */
    private val QUICK_TONE_BAND_IDS = setOf("sub", "bass", "mid", "treble")

    private data class Biquad(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a0: Double,
        val a1: Double,
        val a2: Double
    )

    private fun biquadMagnitudeDb(frequencyHz: Float, sampleRateHz: Float, filter: Biquad): Float {
        val fs = if (sampleRateHz > 1_000f) sampleRateHz else 48_000f
        val frequency = frequencyHz.coerceIn(1f, fs * 0.49f)
        val w = 2.0 * Math.PI * frequency / fs
        val cosW = Math.cos(w)
        val cos2W = Math.cos(2.0 * w)
        val sinW = Math.sin(w)
        val sin2W = Math.sin(2.0 * w)
        val numReal = (filter.b0 + filter.b1 * cosW + filter.b2 * cos2W) / filter.a0
        val numImag = (-filter.b1 * sinW - filter.b2 * sin2W) / filter.a0
        val denReal = (filter.a0 + filter.a1 * cosW + filter.a2 * cos2W) / filter.a0
        val denImag = (-filter.a1 * sinW - filter.a2 * sin2W) / filter.a0
        val numerator = numReal * numReal + numImag * numImag
        val denominator = denReal * denReal + denImag * denImag
        if (denominator < 1e-12) return 0f
        return (10.0 * Math.log10(max(numerator / denominator, 1e-12))).toFloat()
    }

    private fun shelfMagnitudeDb(
        frequencyHz: Float,
        centerHz: Float,
        gainDb: Float,
        q: Float,
        sampleRateHz: Float,
        lowShelf: Boolean
    ): Float {
        if (abs(gainDb) < 0.05f) return 0f
        val fs = if (sampleRateHz > 1_000f) sampleRateHz else 48_000f
        val f0 = centerHz.coerceIn(10f, fs * 0.49f)
        val a = Math.pow(10.0, gainDb / 40.0)
        val w0 = 2.0 * Math.PI * f0 / fs
        val cosW0 = Math.cos(w0)
        val sinW0 = Math.sin(w0)
        val slope = (1.0 / (2.0 * q.coerceIn(0.1f, 10f).let { it * it }))
            .coerceIn(0.1, 2.0)
        val alpha = sinW0 / 2.0 * kotlin.math.sqrt(
            ((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0).coerceAtLeast(0.0)
        )
        val beta = 2.0 * kotlin.math.sqrt(a) * alpha
        val filter = if (lowShelf) {
            Biquad(
                a * ((a + 1.0) - (a - 1.0) * cosW0 + beta),
                2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0),
                a * ((a + 1.0) - (a - 1.0) * cosW0 - beta),
                (a + 1.0) + (a - 1.0) * cosW0 + beta,
                -2.0 * ((a - 1.0) + (a + 1.0) * cosW0),
                (a + 1.0) + (a - 1.0) * cosW0 - beta
            )
        } else {
            Biquad(
                a * ((a + 1.0) + (a - 1.0) * cosW0 + beta),
                -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0),
                a * ((a + 1.0) + (a - 1.0) * cosW0 - beta),
                (a + 1.0) - (a - 1.0) * cosW0 + beta,
                2.0 * ((a - 1.0) - (a + 1.0) * cosW0),
                (a + 1.0) - (a - 1.0) * cosW0 - beta
            )
        }
        return biquadMagnitudeDb(frequencyHz, fs, filter)
    }

    private fun passFilterMagnitudeDb(
        frequencyHz: Float,
        cutoffHz: Float,
        q: Float,
        sampleRateHz: Float,
        highPass: Boolean
    ): Float {
        val fs = if (sampleRateHz > 1_000f) sampleRateHz else 48_000f
        val f0 = cutoffHz.coerceIn(10f, fs * 0.49f)
        val w0 = 2.0 * Math.PI * f0 / fs
        val cosW0 = Math.cos(w0)
        val alpha = Math.sin(w0) / (2.0 * q.coerceIn(0.1f, 20f))
        val filter = if (highPass) {
            Biquad(
                (1.0 + cosW0) / 2.0,
                -(1.0 + cosW0),
                (1.0 + cosW0) / 2.0,
                1.0 + alpha,
                -2.0 * cosW0,
                1.0 - alpha
            )
        } else {
            Biquad(
                (1.0 - cosW0) / 2.0,
                1.0 - cosW0,
                (1.0 - cosW0) / 2.0,
                1.0 + alpha,
                -2.0 * cosW0,
                1.0 - alpha
            )
        }
        return biquadMagnitudeDb(frequencyHz, fs, filter)
    }

    /** Filtros auxiliares calculados con biquads RBJ y Q Butterworth para HPF/LPF. */
    fun auxiliaryFilterGainDb(
        filters: EqFilters,
        frequencyHz: Float,
        sampleRateHz: Float = 48_000f
    ): Float {
        if (frequencyHz <= 0f) return 0f
        var gain = 0f
        if (filters.lowShelfEnabled && filters.lowShelfGainDb != 0f) {
            gain += shelfMagnitudeDb(
                frequencyHz,
                filters.lowShelfHz,
                filters.lowShelfGainDb,
                q = 0.707f,
                sampleRateHz = sampleRateHz,
                lowShelf = true
            )
        }
        if (filters.highShelfEnabled && filters.highShelfGainDb != 0f) {
            gain += shelfMagnitudeDb(
                frequencyHz,
                filters.highShelfHz,
                filters.highShelfGainDb,
                q = 0.707f,
                sampleRateHz = sampleRateHz,
                lowShelf = false
            )
        }
        if (filters.hpfEnabled) {
            gain += passFilterMagnitudeDb(frequencyHz, filters.hpfCutoffHz, 0.707f, sampleRateHz, highPass = true)
        }
        if (filters.lpfEnabled) {
            gain += passFilterMagnitudeDb(frequencyHz, filters.lpfCutoffHz, 0.707f, sampleRateHz, highPass = false)
        }
        return gain.coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
    }

    /** Respuesta de tono: filtros paramétricos RBJ o controles rápidos con transiciones suaves. */
    fun parametricToneGainDb(
        tone: ToneControls,
        frequencyHz: Float,
        sampleRateHz: Float = 48_000f
    ): Float {
        if (tone.bands.isEmpty()) {
            val lowHz = tone.bassFrequencyHz.coerceIn(MIN_HZ, 1_000f)
            val highHz = tone.trebleFrequencyHz.coerceIn(lowHz + 50f, MAX_HZ)
            val midHz = sqrt(lowHz * highHz)
            val midQ = (midHz / (highHz - lowHz)).coerceIn(0.1f, 20f)
            return (
                shelfMagnitudeDb(frequencyHz, tone.subCutoffHz, tone.subDb, 0.707f, sampleRateHz, true) +
                    peakingMagnitudeDb(frequencyHz, lowHz, tone.bassDb, 1f, sampleRateHz) +
                    peakingMagnitudeDb(frequencyHz, midHz, tone.midDb, midQ, sampleRateHz) +
                    shelfMagnitudeDb(frequencyHz, highHz, tone.trebleDb, 0.707f, sampleRateHz, false)
                ).coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
        }

        var toneGain = 0f
        for (band in tone.bands) {
            val isQuick = band.id in QUICK_TONE_BAND_IDS
            // Los 4 controles rápidos son independientes del interruptor de la banda
            // paramétrica: mover "Graves" en Ajustar siempre debe oírse.
            if (!band.enabled && !isQuick) continue
            val gainDb = when (band.id) {
                "sub" -> tone.subDb
                "bass" -> tone.bassDb
                "mid" -> tone.midDb
                "treble" -> tone.trebleDb
                else -> band.gainDb
            }
            // El sub-bajo usa el corte configurable (20–100 Hz), no la frecuencia fija
            // de la banda paramétrica, para que el deslizador se oía en todo el rango sub.
            val frequency = (if (band.id == "sub") tone.subCutoffHz else band.frequencyHz)
                .coerceIn(10f, sampleRateHz * 0.49f)
            val q = band.q.coerceIn(0.1f, 20f)
            toneGain += when (band.filterType) {
                "LOW_SHELF" -> shelfMagnitudeDb(frequencyHz, frequency, gainDb, q, sampleRateHz, true)
                "HIGH_SHELF" -> shelfMagnitudeDb(frequencyHz, frequency, gainDb, q, sampleRateHz, false)
                "HIGH_PASS" -> passFilterMagnitudeDb(frequencyHz, frequency, q, sampleRateHz, highPass = true)
                "LOW_PASS" -> passFilterMagnitudeDb(frequencyHz, frequency, q, sampleRateHz, highPass = false)
                "NOTCH" -> peakingMagnitudeDb(frequencyHz, frequency, -abs(gainDb), q, sampleRateHz)
                else -> peakingMagnitudeDb(frequencyHz, frequency, gainDb, q, sampleRateHz)
            }
        }
        return toneGain.coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
    }

    /** Refuerzo sub-bajo consultado por frecuencia, con estantería RBJ real. */
    fun subBoostDb(state: EqualizerState, frequencyHz: Float): Float =
        shelfMagnitudeDb(
            frequencyHz,
            state.tone.subCutoffHz,
            state.tone.subDb,
            0.707f,
            48_000f,
            lowShelf = true
        )

    /** Ganancia final de una banda del PreEq (base + filtros + tono). */
    fun preEqBandGainDb(
        state: EqualizerState,
        bandGainDb: Float,
        centerHz: Float,
        eqActive: Boolean
    ): Float {
        if (state.bypass) return 0f
        val tone = parametricToneGainDb(state.tone, centerHz)
        // Tono y filtros auxiliares son controles independientes del módulo de
        // 25 bandas: deben sonar aunque el usuario apague el ecualizador gráfico.
        val filters = auxiliaryFilterGainDb(state.filters, centerHz)
        val base = if (eqActive) bandGainDb else 0f
        return (base + filters + tone).coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
    }

    /** Respuesta EQ continua compartida por el gráfico y los backends de audio. */
    fun curveGainDb(state: EqualizerState, frequencyHz: Float, sampleRateHz: Float): Float {
        if (state.bypass || frequencyHz <= 0f) return 0f
        val fs = if (sampleRateHz > 1_000f) sampleRateHz else 48_000f
        val frequency = frequencyHz.coerceIn(MIN_HZ, minOf(MAX_HZ, fs * 0.49f))
        val eqActive = state.modules.equalizer
        var gain = 0.0

        if (eqActive) {
            for (band in activeBands(state, state.bands)) {
                if (!band.enabled) continue
                gain += peakingMagnitudeDb(
                    frequencyHz = frequency,
                    centerHz = band.frequencyHz,
                    gainDb = band.gainDb,
                    q = eqBandQForFrequency(band.frequencyHz),
                    sampleRateHz = fs
                ).toDouble()
            }
        }

        // HPF, LPF, estanterías y tono se aplican siempre que no haya bypass,
        // sin depender del interruptor del ecualizador de 25 bandas.
        gain += auxiliaryFilterGainDb(state.filters, frequency, fs).toDouble()
        gain += parametricToneGainDb(state.tone, frequency, fs).toDouble()
        return gain.toFloat().coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
    }

    data class DynamicsProcessingBand(
        val cutoffFrequencyHz: Float,
        val centerFrequencyHz: Float,
        val gainDb: Float
    )

    /**
     * Rejilla para PreEq: cada banda muestrea la curva en su centro geométrico. En las
     * bandas graves que contienen varios centros de fader también se prueban esos centros
     * y se conserva la ganancia con mayor magnitud y su signo; los faders de ese bloque
     * comparten deliberadamente la respuesta de una sola banda DP.
     *
     * Android reparte el PreEq en bins FFT de ~47 Hz y descarta las bandas más finas.
     * Por eso los primeros intervalos se ensanchan hasta al menos un bin; el resto
     * conserva el espaciado logarítmico.
     */
    fun androidPreEqGrid(
        state: EqualizerState,
        bandCount: Int,
        sampleRateHz: Float
    ): List<DynamicsProcessingBand> {
        val count = bandCount.coerceAtLeast(1)
        val fs = if (sampleRateHz > 1_000f) sampleRateHz else 48_000f
        val maxHz = minOf(MAX_HZ, fs * 0.49f)

        var lowerHz = MIN_HZ
        var widened = 0
        while (widened < count - 1) {
            val remaining = count - widened
            val candidate = Math.pow((maxHz / lowerHz).toDouble(), 1.0 / remaining)
            if (lowerHz.toDouble() * (candidate - 1.0) >= MIN_DSP_BAND_WIDTH_HZ) break
            lowerHz = (lowerHz + MIN_DSP_BAND_WIDTH_HZ).coerceAtMost(maxHz * 0.5f)
            widened++
        }
        val ratio = Math.pow((maxHz / lowerHz).toDouble(), 1.0 / (count - widened)).toFloat()

        var cursorHz = MIN_HZ
        return List(count) { index ->
            val cutoffHz = when {
                index == count - 1 -> maxHz
                index < widened -> (cursorHz + MIN_DSP_BAND_WIDTH_HZ).coerceAtMost(maxHz)
                else -> (cursorHz * ratio).coerceAtMost(maxHz)
            }
            val centerHz = sqrt(cursorHz * cutoffHz)
            val centerGain = curveGainDb(state, centerHz, fs)
            val faderCenters = if (cursorHz < 150f) {
                EQUALIZER_BAND_CENTERS_HZ.filter { it >= cursorHz && it <= cutoffHz && it <= 150f }
            } else {
                emptyList()
            }
            val sampledGain = if (faderCenters.size > 1) {
                (listOf(centerGain) + faderCenters.map { curveGainDb(state, it, fs) })
                    .maxByOrNull(::abs) ?: centerGain
            } else {
                centerGain
            }
            val band = DynamicsProcessingBand(
                cutoffFrequencyHz = cutoffHz,
                centerFrequencyHz = centerHz,
                gainDb = sampledGain
            )
            cursorHz = cutoffHz
            band
        }
    }

    /** Corte superior de cada banda visible, centrado entre los dos faders vecinos. */
    fun bandCutoffsForCenters(centersHz: List<Float>): FloatArray {
        return FloatArray(centersHz.size) { index ->
            if (index == centersHz.lastIndex) {
                MAX_HZ
            } else {
                sqrt(
                    centersHz[index].coerceIn(MIN_HZ, MAX_HZ) *
                        centersHz[index + 1].coerceIn(MIN_HZ, MAX_HZ)
                ).coerceIn(MIN_HZ, MAX_HZ)
            }
        }
    }

    /** Pico positivo muestreado de la misma curva que consume el PreEq y dibuja la UI. */
    fun peakCurveBoostDb(state: EqualizerState, sampleRateHz: Float): Float {
        if (state.bypass) return 0f
        val fs = if (sampleRateHz > 1_000f) sampleRateHz else 48_000f
        val maxHz = minOf(MAX_HZ, fs * 0.49f)
        var peak = 0f
        val steps = 1_024
        for (step in 0..steps) {
            val fraction = step.toDouble() / steps
            val frequency = (MIN_HZ * Math.pow((maxHz / MIN_HZ).toDouble(), fraction)).toFloat()
            peak = max(peak, curveGainDb(state, frequency, fs))
        }
        for (band in activeBands(state, state.bands)) {
            peak = max(peak, curveGainDb(state, band.frequencyHz, fs))
        }
        return peak.coerceAtLeast(0f)
    }

    /** Bandas que el motor activa para `numBands`, completando entradas ausentes con la rejilla base. */
    fun activeBands(state: EqualizerState, bands: List<EqBand>): List<EqBand> {
        val count = state.numBands.coerceIn(20, 25)
        val defaults = generateEqualizerBands(count)
        return List(count) { index ->
            val band = bands.getOrNull(index)
            when {
                band == null -> defaults[index]
                band.frequencyHz <= 0f -> band.copy(frequencyHz = defaults[index].frequencyHz)
                else -> band
            }
        }
    }

    /** Ganancia efectiva de cada banda activa de la rejilla, lista para dibujar o procesar. */
    fun effectiveBandGains(state: EqualizerState, bands: List<EqBand>): FloatArray {
        val eqActive = !state.bypass && state.modules.equalizer
        val activeBands = activeBands(state, bands)
        return FloatArray(activeBands.size) { index ->
            val band = activeBands[index]
            val base = if (band.enabled) band.gainDb else 0f
            preEqBandGainDb(state, base, band.frequencyHz, eqActive)
        }
    }

    /**
     * Headroom estimado a partir de la curva. Se conserva como referencia y para
     * el cálculo informativo de AutoPreamp, pero NO se resta de la salida: atenuar
     * todo el espectro al subir un fader era justamente lo que hacía que el audio
     * se percibiera más bajo y "opaco". La protección real la hace el limitador.
     */
    fun headroomDb(
        state: EqualizerState,
        peakBoostDb: Float,
        isBluetooth: Boolean,
        sampleRateHz: Float = 48_000f
    ): Float {
        if (state.bypass) return 0f
        val boost = peakBoostDb.coerceAtLeast(0f)
        val codecMargin = if (isBluetooth) 2.0f else 0.5f
        val baseHeadroom = if (state.autoPreamp) {
            if (boost > TARGET_HEADROOM_DB) {
                (boost - TARGET_HEADROOM_DB + codecMargin).coerceIn(0f, MAX_STATIC_HEADROOM_DB)
            } else {
                0f
            }
        } else {
            if (isBluetooth && boost > BLUETOOTH_SAFE_BOOST_DB) {
                ((boost - BLUETOOTH_SAFE_BOOST_DB) * 0.75f).coerceIn(0f, MAX_STATIC_HEADROOM_DB)
            } else {
                0f
            }
        }
        val lowBoost = (0..64).maxOfOrNull { step ->
            val frequency = 20f + (130f * step / 64f)
            curveGainDb(state, frequency, sampleRateHz).coerceAtLeast(0f)
        } ?: 0f
        val profileMargin = if (lowBoost > 0.05f) state.outputExtraHeadroomDb.coerceAtLeast(0f) else 0f
        return baseHeadroom + profileMargin
    }

    /** Pico positivo combinado de la respuesta de las bandas activas. */
    fun peakResponseBoostDb(
        gainsDb: FloatArray,
        bands: List<EqBand>,
        sampleRateHz: Float,
        responseModel: ResponseModel
    ): Float {
        val bandCount = minOf(gainsDb.size, bands.size)
        if (bandCount == 0) return 0f

        if (responseModel == ResponseModel.ANDROID_DYNAMICS_PROCESSING) {
            return (0 until bandCount).maxOfOrNull { gainsDb[it].coerceAtLeast(0f) } ?: 0f
        }

        val fs = if (sampleRateHz > 1_000f) sampleRateHz else 48_000f
        val maxHz = MAX_HZ.coerceAtMost(fs * 0.49f)
        if (maxHz <= MIN_HZ) return 0f

        fun combinedGainAt(frequencyHz: Float): Float = (0 until bandCount).sumOf { index ->
            val gain = gainsDb[index]
            if (abs(gain) < 0.05f) 0.0 else peakingMagnitudeDb(
                frequencyHz = frequencyHz,
                centerHz = bands[index].frequencyHz,
                gainDb = gain,
                q = bands[index].q,
                sampleRateHz = fs
            ).toDouble()
        }.toFloat()

        var peak = 0f
        val steps = 512
        for (step in 0..steps) {
            val fraction = step.toFloat() / steps
            val frequency = MIN_HZ * Math.pow((maxHz / MIN_HZ).toDouble(), fraction.toDouble()).toFloat()
            peak = max(peak, combinedGainAt(frequency))
        }
        for (index in 0 until bandCount) {
            peak = max(peak, combinedGainAt(bands[index].frequencyHz))
        }
        return peak.coerceAtLeast(0f)
    }

    /** Pico real aproximado de la cascada nativa: bandas peaking más filtros y tono RBJ. */
    fun nativePeakResponseBoostDb(
        state: EqualizerState,
        gainsDb: FloatArray,
        bands: List<EqBand>,
        sampleRateHz: Float
    ): Float {
        if (state.bypass) return 0f
        val bandCount = minOf(gainsDb.size, bands.size)
        val fs = if (sampleRateHz > 1_000f) sampleRateHz else 48_000f
        val maxHz = MAX_HZ.coerceAtMost(fs * 0.49f)

        fun combinedGainAt(frequencyHz: Float): Float {
            var gain = 0f
            if (state.modules.equalizer) {
                for (index in 0 until bandCount) {
                    val bandGain = gainsDb[index]
                    if (abs(bandGain) >= 0.05f) {
                        gain += peakingMagnitudeDb(
                            frequencyHz,
                            bands[index].frequencyHz,
                            bandGain,
                            eqBandQForFrequency(bands[index].frequencyHz),
                            fs
                        )
                    }
                }
            }
            gain += auxiliaryFilterGainDb(state.filters, frequencyHz, fs)
            gain += parametricToneGainDb(state.tone, frequencyHz, fs)
            return gain
        }

        var peak = 0f
        val steps = 1_024
        for (step in 0..steps) {
            val fraction = step.toDouble() / steps
            val frequency = (MIN_HZ * Math.pow((maxHz / MIN_HZ).toDouble(), fraction)).toFloat()
            peak = max(peak, combinedGainAt(frequency))
        }
        for (band in bands) peak = max(peak, combinedGainAt(band.frequencyHz))
        return peak.coerceAtLeast(0f)
    }

    /**
     * Ganancia global de entrada: SOLO el Preamp manual elegido por el usuario.
     *
     * Los realces de banda, tono y filtros no restan ganancia global. Si la suma
     * de Preamp + curva supera el techo, el limitador de seguridad controla los
     * picos sin bajar el volumen medio ni "opacar" el sonido.
     *
     * `gainsDb`, `isBluetooth`, `responseModel` y `sampleRateHz` se mantienen en
     * la firma para conservar la API compartida con los motores y la UI.
     */
    fun flatGainDb(
        state: EqualizerState,
        @Suppress("UNUSED_PARAMETER") gainsDb: FloatArray,
        @Suppress("UNUSED_PARAMETER") isBluetooth: Boolean,
        @Suppress("UNUSED_PARAMETER") responseModel: ResponseModel = ResponseModel.ANDROID_DYNAMICS_PROCESSING,
        @Suppress("UNUSED_PARAMETER") sampleRateHz: Float = 48_000f
    ): Float {
        if (state.bypass) return 0f
        return state.preampDb.coerceIn(-60f, 36f)
    }

    /**
     * Indica si la Auto-Protección debe armar el limitador de seguridad.
     *
     * Es determinista: con la Auto-Protección encendida el limitador queda armado aunque
     * la curva sea plana y el Preamp esté a 0 dB. Así el interruptor tiene un efecto real
     * y comprobable en todas las cadenas; antes sólo actuaba si había realce positivo.
     * El limitador manual (`modules.limiter`) sigue funcionando de forma independiente.
     *
     * @param peakBoostDb se conserva por compatibilidad de la API; ya no decide el estado.
     */
    fun safetyLimiterRequired(
        state: EqualizerState,
        @Suppress("UNUSED_PARAMETER") peakBoostDb: Float
    ): Boolean = !state.bypass && state.autoPreamp

    /**
     * Magnitud de un biquad peaking RBJ en dB, utilizada por el backend Oboe.
     * Se respeta la frecuencia de muestreo real en lugar de asumir 48 kHz fijos.
     */
    fun peakingMagnitudeDb(
        frequencyHz: Float,
        centerHz: Float,
        gainDb: Float,
        q: Float = 3.46f,
        sampleRateHz: Float = 48_000f
    ): Float {
        if (abs(gainDb) < 0.05f) return 0f
        val fs = if (sampleRateHz > 1000f) sampleRateHz else 48_000f
        val a = Math.pow(10.0, gainDb / 40.0)
        val safeCenterHz = centerHz.coerceIn(10f, fs * 0.49f)
        val w0 = 2.0 * Math.PI * safeCenterHz / fs
        val safeFrequencyHz = frequencyHz.coerceIn(10f, fs * 0.49f)
        val w = 2.0 * Math.PI * safeFrequencyHz / fs
        val alpha = Math.sin(w0) / (2.0 * q.coerceIn(0.1f, 20f))
        val cosW0 = Math.cos(w0)

        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cosW0
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cosW0
        val a2 = 1.0 - alpha / a

        val cosW = Math.cos(w)
        val cos2W = Math.cos(2.0 * w)
        val sinW = Math.sin(w)
        val sin2W = Math.sin(2.0 * w)

        val numReal = (b0 + b1 * cosW + b2 * cos2W) / a0
        val numImag = (-b1 * sinW - b2 * sin2W) / a0
        val denReal = (a0 + a1 * cosW + a2 * cos2W) / a0
        val denImag = (-a1 * sinW - a2 * sin2W) / a0

        val numMagSq = numReal * numReal + numImag * numImag
        val denMagSq = denReal * denReal + denImag * denImag
        if (denMagSq < 1e-12) return 0f
        return (10.0 * Math.log10(max(numMagSq / denMagSq, 1e-12))).toFloat()
    }

    /** Instantánea inmutable de la curva; el render solo la consulta. */
    data class Snapshot(
        val bands: List<EqBand>,
        val gainsDb: FloatArray,
        val flatDb: Float,
        val sampleRateHz: Float,
        val responseModel: ResponseModel = ResponseModel.ANDROID_DYNAMICS_PROCESSING,
        val sourceState: EqualizerState? = null
    ) {
        /** Ganancia total (dB) a una frecuencia dada. */
        fun gainAt(frequencyHz: Float): Float {
            sourceState?.let { state ->
                return flatDb + curveGainDb(state, frequencyHz, sampleRateHz)
            }
            val equalizerGain = when (responseModel) {
                ResponseModel.ANDROID_DYNAMICS_PROCESSING -> {
                    val bandIndex = bands.indexOfFirst { frequencyHz <= it.frequencyHz }
                        .let { if (it >= 0) it else bands.lastIndex }
                    gainsDb.getOrNull(bandIndex) ?: 0f
                }
                ResponseModel.NATIVE_BIQUAD -> {
                    bands.indices.sumOf { index ->
                        val gain = gainsDb.getOrNull(index) ?: 0f
                        if (abs(gain) < 0.05f) 0.0 else peakingMagnitudeDb(
                            frequencyHz = frequencyHz,
                            centerHz = bands[index].frequencyHz,
                            gainDb = gain,
                            q = bands[index].q,
                            sampleRateHz = sampleRateHz
                        ).toDouble()
                    }.toFloat()
                }
            }
            return flatDb + equalizerGain
        }
    }

    fun snapshot(
        state: EqualizerState,
        bands: List<EqBand>,
        sampleRateHz: Int,
        isBluetooth: Boolean,
        responseModel: ResponseModel = ResponseModel.ANDROID_DYNAMICS_PROCESSING
    ): Snapshot {
        val activeBands = activeBands(state, bands)
        val responseState = state.copy(bands = activeBands)
        val responseSampleRate = if (sampleRateHz > 1000) sampleRateHz.toFloat() else 48_000f
        val gains = FloatArray(activeBands.size) { index ->
            curveGainDb(responseState, activeBands[index].frequencyHz, responseSampleRate)
        }
        return Snapshot(
            bands = activeBands,
            gainsDb = gains,
            flatDb = flatGainDb(responseState, gains, isBluetooth, responseModel, responseSampleRate),
            sampleRateHz = responseSampleRate,
            responseModel = responseModel,
            sourceState = responseState
        )
    }

    /** Muestreo logarítmico 20 Hz – 20 kHz para dibujar la curva. */
    fun sampleCurve(snapshot: Snapshot, steps: Int = 120): FloatArray {
        val count = steps.coerceAtLeast(2)
        return FloatArray(count + 1) { i ->
            val t = i.toFloat() / count
            val frequency = MIN_HZ * Math.pow((MAX_HZ / MIN_HZ).toDouble(), t.toDouble()).toFloat()
            snapshot.gainAt(frequency)
        }
    }

    /** Frecuencia correspondiente a una posición normalizada del eje X logarítmico. */
    fun frequencyAt(fraction: Float): Float =
        MIN_HZ * Math.pow((MAX_HZ / MIN_HZ).toDouble(), fraction.coerceIn(0f, 1f).toDouble()).toFloat()

    /** Posición normalizada del eje X para una frecuencia. */
    fun fractionFor(frequencyHz: Float): Float {
        val f = frequencyHz.coerceIn(MIN_HZ, MAX_HZ)
        return (ln(f / MIN_HZ) / ln(MAX_HZ / MIN_HZ)).coerceIn(0f, 1f)
    }
}
