package com.auraline.core.audio

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** Funciones puras para convertir y animar el espectro capturado por [android.media.audiofx.Visualizer]. */
object AuraLineSpectrumMath {

    const val DEFAULT_RESOLUTION = 192
    const val MIN_HZ = 20f
    const val MAX_HZ = 20_000f
    const val FLOOR_DBFS = -80f

    /** Mapea la FFT a una rejilla logarítmica con promedio de energía e interpolación entre bins. */
    fun fftToLogSpectrum(
        fft: ByteArray,
        sampleRateHz: Float,
        pointCount: Int = DEFAULT_RESOLUTION,
        minHz: Float = MIN_HZ,
        maxHz: Float = MAX_HZ,
        floorDbfs: Float = FLOOR_DBFS,
        tiltDbPerOctave: Float = 0f
    ): FloatArray {
        if (pointCount <= 0) return FloatArray(0)
        val result = FloatArray(pointCount)
        val bins = fft.size / 2
        if (bins < 2 || sampleRateHz <= 0f || minHz <= 0f || maxHz <= minHz) return result

        val binHz = sampleRateHz / (bins * 2f)
        val minLog = log10(minHz)
        val maxLog = log10(maxHz)
        val logStep = if (pointCount > 1) (maxLog - minLog) / (pointCount - 1) else 0f
        val pointRatio = 10.0.pow(logStep.toDouble()).toFloat()
        val halfPointRatio = sqrt(pointRatio)
        val tiltOctavesAtMin = (minLog - log10(1_000f)) / log10(2f)
        val tiltOctavesPerPoint = logStep / log10(2f)
        var centerHz = minHz

        for (index in result.indices) {
            if (index > 0) centerHz *= pointRatio
            val lowHz = if (index == 0) minHz else centerHz / halfPointRatio
            val highHz = if (index == result.lastIndex) maxHz else centerHz * halfPointRatio

            val meanPower = (
                interpolatedPower(fft, bins, lowHz / binHz) +
                    4f * interpolatedPower(fft, bins, centerHz / binHz) +
                    interpolatedPower(fft, bins, highHz / binHz)
                ) / 6f
            val dbfs = 10f * log10(meanPower.coerceAtLeast(1e-8f)) +
                tiltDbPerOctave * (tiltOctavesAtMin + index * tiltOctavesPerPoint)
            result[index] = ((dbfs - floorDbfs) / -floorDbfs).coerceIn(0f, 1f)
        }
        return result
    }

    /** Ataque rápido y liberación lenta, usando el tiempo transcurrido y no la tasa de captura. */
    fun smoothSpectrumInto(
        previous: FloatArray,
        target: FloatArray,
        deltaSeconds: Float,
        output: FloatArray,
        attackSeconds: Float = 0.045f,
        releaseSeconds: Float = 0.32f
    ) {
        val delta = deltaSeconds.coerceIn(0f, 0.25f)
        for (index in output.indices) {
            val current = previous.getOrElse(index) { 0f }
            val desired = target.getOrElse(index) { 0f }.coerceIn(0f, 1f)
            val timeConstant = if (desired > current) attackSeconds else releaseSeconds
            val alpha = if (delta <= 0f) 0f else 1f - exp(-delta / timeConstant.coerceAtLeast(0.001f))
            output[index] = current + (desired - current) * alpha
        }
    }

    /** Devuelve un pulso 0..1 cuando la energía de graves sube de forma abrupta. */
    fun detectBassTransient(previous: FloatArray, current: FloatArray): Float {
        val count = minOf(previous.size, current.size, (minOf(previous.size, current.size) / 5).coerceAtLeast(1))
        if (count == 0) return 0f
        var oldEnergy = 0f
        var newEnergy = 0f
        for (index in 0 until count) {
            oldEnergy += previous[index]
            newEnergy += current[index]
        }
        val rise = (newEnergy - oldEnergy) / count
        return ((rise - 0.045f) / 0.28f).coerceIn(0f, 1f)
    }

    private fun interpolatedPower(fft: ByteArray, bins: Int, binPosition: Float): Float {
        val position = binPosition.coerceIn(0f, (bins - 1).toFloat())
        val lower = position.toInt().coerceIn(1, bins - 1)
        val upper = (lower + 1).coerceAtMost(bins - 1)
        val fraction = (position - lower).coerceIn(0f, 1f)
        val lowerPower = binPower(fft, lower)
        val upperPower = binPower(fft, upper)
        val interpolated = lowerPower + (upperPower - lowerPower) * fraction
        // Bajo el primer bin no hay resolución física; interpolar desde cero evita una meseta artificial.
        return if (position < 1f) lowerPower * position * position else interpolated
    }

    private fun binPower(fft: ByteArray, bin: Int): Float {
        val real = fft[bin * 2].toFloat()
        val imaginary = fft[bin * 2 + 1].toFloat()
        return (real * real + imaginary * imaginary) / (128f * 128f)
    }
}