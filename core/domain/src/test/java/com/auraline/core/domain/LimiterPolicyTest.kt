package com.auraline.core.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La Auto-Protección debe ser un estado determinista: encendida arma el limitador en
 * todas las cadenas; apagada sólo lo deja actuar si el usuario encendió el limitador
 * manual o si el perfil acústico del dispositivo lo exige.
 */
class LimiterPolicyTest {

    private val flat = EqualizerState(
        bands = generateEqualizerBands(25),
        preampDb = 0f,
        autoPreamp = false
    )

    @Test
    fun autoProtectionOffWithFlatCurveLeavesLimiterReleased() {
        assertFalse(flat.isAutoProtectionEnabled())
        assertFalse(flat.isLimiterEngaged())
    }

    @Test
    fun autoProtectionOnArmsLimiterEvenWithoutPositiveGain() {
        val armed = flat.copy(autoPreamp = true)
        assertTrue(armed.isAutoProtectionEnabled())
        assertTrue(armed.isLimiterEngaged())
        // También con Preamp negativo: el limitador queda armado, no depende del realce.
        assertTrue(armed.copy(preampDb = -12f).isLimiterEngaged())
    }

    @Test
    fun manualLimiterStillWorksWhenAutoProtectionIsOff() {
        val manual = flat.copy(modules = ModuleState(limiter = true))
        assertFalse(manual.isAutoProtectionEnabled())
        assertTrue(manual.isLimiterEngaged())
    }

    @Test
    fun deviceAcousticProtectionStillWorksWhenAutoProtectionIsOff() {
        val protectedDevice = flat.copy(outputLimiterCeilingDb = -2f)
        assertTrue(protectedDevice.isLimiterEngaged())
    }

    @Test
    fun bypassReleasesEveryLimiter() {
        val bypassed = flat.copy(autoPreamp = true, bypass = true, modules = ModuleState(limiter = true))
        assertFalse(bypassed.isAutoProtectionEnabled())
        assertFalse(bypassed.isLimiterEngaged())
    }
}
