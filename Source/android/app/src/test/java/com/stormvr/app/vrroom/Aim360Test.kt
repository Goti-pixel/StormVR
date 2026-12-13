package com.stormvr.app.vrroom

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Aim360Test {
    @Test fun bothFingersCanTurnRepeatedlyInEitherDirection() {
        val aim = FingerAim(40f, 28f)
        repeat(20) {
            aim.rotateBy(0, 1f, 0.5f)
            aim.rotateBy(1, -1f, -0.5f)
        }
        assertEquals(80f, aim.yaw[0], 0.001f)
        assertEquals(-80f, aim.yaw[1], 0.001f)
        assertEquals(-44.8f, aim.pitch[0], 0.001f)
        assertEquals(44.8f, aim.pitch[1], 0.001f)

        aim.rotateBy(0, -2f, 0f)
        assertEquals(0f, aim.yaw[0], 0.001f)
        assertEquals(-80f, aim.yaw[1], 0.001f)
    }

    @Test fun crossingTheRearSeamKeepsTheDirectionAndShortestDeltaContinuous() {
        val aim = FingerAim(40f, 28f)
        aim.rotateBy(0, 179f / 40f, 0f)
        val before = aim.yaw[0]
        aim.rotateBy(0, 2f / 40f, 0f)
        val after = aim.yaw[0]
        assertEquals(-179f, after, 0.001f)
        assertEquals(2f, wrapDegrees(after - before), 0.001f)
        assertEquals(-2f, wrapDegrees(before - after), 0.001f)
        val radians = Math.toRadians((after - before).toDouble())
        assertTrue(cos(radians) > 0.999)
    }

    @Test fun rearwardRayCanSelectARotatedScreenOnlyWhenItIsInItsPath() {
        val state = VrState()
        val hit = FloatArray(2)
        state.rox[0] = 0f
        state.roy[0] = 0f
        state.roz[0] = 0f
        state.setAimDirection(0, 0f, -1f, 0f)
        state.setAimDirection(1, 0f, 1f, 0f)
        for (curved in listOf(true, false)) {
            state.curved = curved
            state.scrAz = 0f
            assertFalse(state.intersectAim(0, hit))
            assertTrue(state.intersectAim(1, hit))
            state.scrAz = 180f
            assertTrue(state.intersectAim(0, hit))
            assertEquals(0f, hit[0], 0.001f)
            assertFalse(state.intersectAim(1, hit))
        }
    }

    @Test fun saberGainPreservesForwardSensitivityWithoutReversingThroughAnyQuadrant() {
        val limit = PI.toFloat()
        for (gain in listOf(1f, 1.7f, 3f)) {
            assertEquals(0.2f * gain, applySaberGain(0.2f, gain, limit), 0.001f)
            var previous = -limit
            for (degrees in -179..180) {
                val angle = Math.toRadians(degrees.toDouble()).toFloat()
                val mapped = applySaberGain(angle, gain, limit)
                assertTrue(mapped > previous)
                previous = mapped
            }
            assertEquals(-1f, cos(applySaberGain(limit, gain, limit)), 0.001f)
            assertEquals(0f, sin(applySaberGain(-limit, gain, limit)), 0.001f)
        }
    }
}
