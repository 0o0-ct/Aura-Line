package com.auraline.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10

class AuraLineSpectrumMathTest {

    @Test
    fun fftUsesFixedDbfsScaleAndLogarithmicResolution() {
        val loudFft = ByteArray(1_024).apply { this[8] = 64 }
        val quietFft = ByteArray(1_024).apply { this[8] = 16 }

        val loud = AuraLineSpectrumMath.fftToLogSpectrum(loudFft, 48_000f)
        val quiet = AuraLineSpectrumMath.fftToLogSpectrum(quietFft, 48_000f)
        val silent = AuraLineSpectrumMath.fftToLogSpectrum(ByteArray(1_024), 48_000f)
        val indexAt187Hz = (log10(187.5f / AuraLineSpectrumMath.MIN_HZ) /
            log10(AuraLineSpectrumMath.MAX_HZ / AuraLineSpectrumMath.MIN_HZ) * (loud.lastIndex)).toInt()

        assertEquals(192, loud.size)
        assertTrue("La FFT más intensa debe permanecer más alta que la débil", loud[indexAt187Hz] > quiet[indexAt187Hz])
        assertTrue("La escala absoluta no debe normalizar cada trama a 1", quiet[indexAt187Hz] < 1f)
        assertTrue("El silencio digital debe caer al suelo calibrado", silent.all { it == 0f })
        assertTrue(loud.all { it in 0f..1f })
    }

    @Test
    fun smoothingHasFastAttackAndTimeBasedSlowRelease() {
        val previous = FloatArray(8) { 0.1f }
        val target = FloatArray(8) { 1f }
        val attacked = FloatArray(8)
        AuraLineSpectrumMath.smoothSpectrumInto(previous, target, 0.016f, attacked)

        val released = FloatArray(8)
        AuraLineSpectrumMath.smoothSpectrumInto(attacked, FloatArray(8), 0.016f, released)

        assertTrue(attacked[0] - previous[0] > attacked[0] - released[0])
        assertTrue(released[0] in 0f..attacked[0])
    }

    @Test
    fun bassTransientDetectsRisingEnergyButIgnoresSteadyAndFallingEnergy() {
        val silence = FloatArray(192)
        val kick = FloatArray(192).apply { for (index in 0 until 40) this[index] = 1f }

        assertEquals(1f, AuraLineSpectrumMath.detectBassTransient(silence, kick), 0.001f)
        assertEquals(0f, AuraLineSpectrumMath.detectBassTransient(kick, kick), 0.001f)
        assertEquals(0f, AuraLineSpectrumMath.detectBassTransient(kick, silence), 0.001f)
    }
}