package com.auraline.core.domain

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

/**
 * Modelo estático de la respuesta que realmente aplica el motor audible
 * (`AuraLineEngine.applyToDynamicsProcessing`) en el PreEq de `DynamicsProcessing`.
 *
 * La UI dibuja este modelo para que la curva diga la verdad: incluye preamp con
 * headroom automático, las 25 bandas, los filtros auxiliares (HPF/LPF/shelves),
 * el tono paramétrico y el refuerzo de sub-bajo, además del bypass A/B.
 *
 * Los módulos dinámicos (compresor, puerta, limitador y reverb) dependen del
 * nivel de la señal, por lo que no tienen una respuesta en frecuencia estática
 * y no se dibujan como curva. La UI lo indica explícitamente.
 *
 * Las fórmulas son un espejo de `AuraLineEngine`: si se cambian allí, deben
 * cambiarse aquí y viceversa. Los tests de `FrequencyResponseTest` protegen
 * esa equivalencia.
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

    private fun toneOffset(state: EqualizerState, centerHz: Float): Float {
        val raw = when {
            centerHz <= state.tone.bassFrequencyHz -> state.tone.bassDb
            centerHz >= state.tone.trebleFrequencyHz -> state.tone.trebleDb
            else -> state.tone.midDb
        }
        return raw.coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
    }

    private fun subBoostAt(state: EqualizerState, centerHz: Float): Float {
        val sub = state.tone.subDb
        if (sub == 0f || centerHz > 100f) return 0f
        val cutoff = state.tone.subCutoffHz.coerceIn(20f, 100f)
        val shaped = when {
            centerHz <= cutoff -> sub
            else -> sub * (1f - (centerHz - cutoff) / (100f - cutoff))
        }
        return shaped.coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
    }

    /** Refuerzo del sub-bajo: el mismo patrón que el motor audible. */
    fun subBoostDb(state: EqualizerState, centerHz: Float): Float = subBoostAt(state, centerHz)

    /** Filtros auxiliares (HPF, LPF y estanterías) plegados en la rejilla de bandas. */
    fun auxiliaryFilterGainDb(filters: EqFilters, centerHz: Float): Float {
        if (centerHz <= 0f) return 0f
        var gain = 0f

        if (filters.lowShelfEnabled && filters.lowShelfGainDb != 0f) {
            val f0 = filters.lowShelfHz.coerceIn(20f, 1000f)
            gain += if (centerHz <= f0) {
                filters.lowShelfGainDb
            } else {
                val ratio = centerHz / f0
                filters.lowShelfGainDb / (1f + (ratio - 1f) * (ratio - 1f) * 2f)
            }
        }

        if (filters.highShelfEnabled && filters.highShelfGainDb != 0f) {
            val f0 = filters.highShelfHz.coerceIn(1000f, 20_000f)
            gain += if (centerHz >= f0) {
                filters.highShelfGainDb
            } else {
                val ratio = f0 / centerHz.coerceAtLeast(10f)
                filters.highShelfGainDb / (1f + (ratio - 1f) * (ratio - 1f) * 2f)
            }
        }

        if (filters.hpfEnabled && centerHz < filters.hpfCutoffHz) {
            gain -= 12f * (1f - centerHz / filters.hpfCutoffHz.coerceAtLeast(10f))
        }

        if (filters.lpfEnabled && centerHz > filters.lpfCutoffHz) {
            gain -= 12f * (1f - filters.lpfCutoffHz.coerceAtLeast(1000f) / centerHz)
        }

        return gain.coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
    }

    /** Tono paramétrico + sub-bajo, tal como lo aplica el PreEq. */
    fun parametricToneGainDb(tone: ToneControls, centerHz: Float): Float {
        if (tone.bands.isEmpty()) {
            return toneOffset(tone.asState(), centerHz) + subBoostAt(tone.asState(), centerHz)
        }
        var toneGain = 0f
        for (tb in tone.bands) {
            if (!tb.enabled) continue
            val f = tb.frequencyHz.coerceAtLeast(10f)
            val g = tb.gainDb
            val q = tb.q.coerceAtLeast(0.1f)
            when (tb.filterType) {
                "LOW_SHELF" -> {
                    if (centerHz <= f) {
                        toneGain += g
                    } else {
                        val ratio = centerHz / f
                        toneGain += g / (1f + (ratio - 1f) * (ratio - 1f) * q)
                    }
                }
                "HIGH_SHELF" -> {
                    if (centerHz >= f) {
                        toneGain += g
                    } else {
                        val ratio = f / centerHz.coerceAtLeast(10f)
                        toneGain += g / (1f + (ratio - 1f) * (ratio - 1f) * q)
                    }
                }
                "NOTCH" -> {
                    val octaveDist = abs(ln(centerHz.coerceAtLeast(10f) / f) / ln(2f))
                    if (octaveDist < 0.25f) toneGain -= abs(g)
                }
                "HIGH_PASS" -> {
                    if (centerHz < f) {
                        toneGain -= abs(g) * (1f - centerHz / f).coerceIn(0f, 1f)
                    }
                }
                "LOW_PASS" -> {
                    if (centerHz > f) {
                        toneGain -= abs(g) * (f / centerHz).coerceIn(0f, 1f)
                    }
                }
                else -> {
                    val octaveDist = abs(ln(centerHz.coerceAtLeast(10f) / f) / ln(2f))
                    val weighting = 1f + (octaveDist * q * 2.0f).let { it * it }
                    toneGain += g / weighting
                }
            }
        }
        toneGain += subBoostAt(tone.asState(), centerHz)
        return toneGain.coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
    }

    private fun ToneControls.asState(): EqualizerState = EqualizerState(tone = this)

    /** Ganancia final de una banda del PreEq (base + filtros + tono). */
    fun preEqBandGainDb(
        state: EqualizerState,
        bandGainDb: Float,
        centerHz: Float,
        eqActive: Boolean
    ): Float {
        if (state.bypass) return 0f
        val tone = parametricToneGainDb(state.tone, centerHz)
        val filters = if (eqActive) auxiliaryFilterGainDb(state.filters, centerHz) else 0f
        val base = if (eqActive) bandGainDb else 0f
        return (base + filters + tone).coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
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

    /** Headroom que el motor resta al preamp. Espejo de `AuraLineEngine.headroomDb`. */
    fun headroomDb(state: EqualizerState, peakBoostDb: Float, isBluetooth: Boolean): Float {
        if (state.bypass) return 0f
        val boost = peakBoostDb.coerceAtLeast(0f)
        val codecMargin = if (isBluetooth) 2.0f else 0.5f
        return if (state.autoPreamp) {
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

    /** Ganancia global de entrada: preamp manual menos headroom, aplicado una sola vez. */
    fun flatGainDb(
        state: EqualizerState,
        gainsDb: FloatArray,
        isBluetooth: Boolean,
        responseModel: ResponseModel = ResponseModel.ANDROID_DYNAMICS_PROCESSING,
        sampleRateHz: Float = 48_000f
    ): Float {
        if (state.bypass) return 0f
        val peak = peakResponseBoostDb(
            gainsDb,
            activeBands(state, state.bands),
            sampleRateHz,
            responseModel
        )
        return (state.preampDb - headroomDb(state, peak, isBluetooth)).coerceIn(-60f, 36f)
    }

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
        val responseModel: ResponseModel = ResponseModel.ANDROID_DYNAMICS_PROCESSING
    ) {
        /** Ganancia total (dB) a una frecuencia dada. */
        fun gainAt(frequencyHz: Float): Float {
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
        val gains = effectiveBandGains(state, activeBands)
        return Snapshot(
            bands = activeBands,
            gainsDb = gains,
            flatDb = flatGainDb(state, gains, isBluetooth, responseModel, sampleRateHz.toFloat()),
            sampleRateHz = if (sampleRateHz > 1000) sampleRateHz.toFloat() else 48_000f,
            responseModel = responseModel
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
