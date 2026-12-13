package com.example

import com.example.data.preferences.UpscalerStrength
import com.example.player.UpscalerDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpscalerDecisionTest {

    @Test
    fun disabledUpscalerReturnsEmptyEffectsList() {
        val effects = UpscalerDecision.buildEffects(
            enabled = false,
            lowResOnly = true,
            videoHeight = 480,
            strength = UpscalerStrength.NORMAL
        )
        assertTrue("Disabled upscaler must pass emptyList() with zero GPU overhead", effects.isEmpty())
    }

    @Test
    fun lowResOnlySkips1080pAndReturnsEmptyList() {
        assertFalse(UpscalerDecision.shouldApplyUpscaler(enabled = true, lowResOnly = true, videoHeight = 1080))
        val effects = UpscalerDecision.buildEffects(
            enabled = true,
            lowResOnly = true,
            videoHeight = 1080,
            strength = UpscalerStrength.HIGH
        )
        assertTrue("1080p with lowResOnly must pass emptyList()", effects.isEmpty())
    }

    @Test
    fun lowResOnlyAppliesAt720pAndBelow() {
        assertTrue(UpscalerDecision.shouldApplyUpscaler(enabled = true, lowResOnly = true, videoHeight = 720))
        assertTrue(UpscalerDecision.shouldApplyUpscaler(enabled = true, lowResOnly = true, videoHeight = 480))
        val effects = UpscalerDecision.buildEffects(
            enabled = true,
            lowResOnly = true,
            videoHeight = 720,
            strength = UpscalerStrength.NORMAL
        )
        assertEquals(1, effects.size)
    }

    @Test
    fun whenLowResOnlyFalseAppliesTo1080p() {
        assertTrue(UpscalerDecision.shouldApplyUpscaler(enabled = true, lowResOnly = false, videoHeight = 1080))
        val effects = UpscalerDecision.buildEffects(
            enabled = true,
            lowResOnly = false,
            videoHeight = 1080,
            strength = UpscalerStrength.LOW
        )
        assertEquals(1, effects.size)
    }
}
