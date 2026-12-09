// SPDX-License-Identifier: GPL-3.0-or-later
package com.gamepad.controller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class StickMathTest {

    @Test
    fun zeroStaysZero() {
        assertPair(0f, 0f, StickMath.shape(0f, 0f, 0.05f))
        assertPair(0f, 0f, StickMath.shape(0.03f, 0.04f, 0.05f))
    }

    @Test
    fun axisInputKeepsFullRange() {
        assertPair(0f, 1f, StickMath.shape(0f, 1f, 0.05f))
        assertPair(1f, 0f, StickMath.shape(1f, 0f, 0.05f))
    }

    @Test
    fun squareGateDiagonalIsClampedToUnitCircle() {
        val (x, y) = StickMath.shape(1f, 1f, 0.05f)
        assertEquals(0.7071f, x, 0.001f)
        assertEquals(0.7071f, y, 0.001f)
        assertEquals(1f, sqrt(x * x + y * y), 0.001f)
    }

    @Test
    fun deadzoneRescalesWithoutChangingDirection() {
        val (x, y) = StickMath.shape(0.5f, 0f, 0.05f)
        assertEquals(0.4737f, x, 0.001f)
        assertEquals(0f, y, 0.001f)
    }

    @Test
    fun clampToUnitCircleLeavesInsideUntouched() {
        assertPair(0.5f, 0f, StickMath.clampToUnitCircle(0.5f, 0f))
        val (x, y) = StickMath.clampToUnitCircle(1f, 1f)
        assertEquals(0.7071f, x, 0.001f)
        assertEquals(0.7071f, y, 0.001f)
    }

    private fun assertPair(expX: Float, expY: Float, actual: Pair<Float, Float>) {
        assertEquals(expX, actual.first, 0.001f)
        assertEquals(expY, actual.second, 0.001f)
    }

    private fun sqrt(v: Float): Float = kotlin.math.sqrt(v)
}
