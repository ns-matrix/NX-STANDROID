package com.nxmatrix.standby.logic

import org.junit.Assert.*
import org.junit.Test

class HeadGestureTest {
    private val detector = HeadGesture()
    private fun pose(time: Long, angle: Float, id: Int? = 1) = detector.update(time, id, angle)
    private fun lean(angle: Float = 26f) {
        for (t in 0L..500L step 100) assertFalse(pose(t, 0f))
        for (t in 600L..1500L step 100) assertFalse(pose(t, angle))
    }

    @Test fun mustReturnToCentreAndWait() {
        lean()
        assertTrue(pose(1600, 3f))
        for (t in 1700L..3600L step 100) assertFalse(pose(t, if (t in 2400L..3400L) 28f else 0f))
    }

    @Test fun eitherSideWorks() {
        lean(-28f)
        assertTrue(pose(1600, 0f))
    }

    @Test fun faceChangeOrGapCancels() {
        lean()
        assertFalse(pose(1600, 0f, 2))
        detector.reset()
        lean()
        assertFalse(pose(2200, 0f))
    }

    @Test fun briefOrSustainedTiltDoesNotTrigger() {
        lean()
        for (t in 1600L..3500L step 100) assertFalse(pose(t, 26f))
        assertFalse(pose(3600, 0f))
        for (t in 3700L..4300L step 100) pose(t, 0f)
        pose(4400, 24f)
        assertFalse(pose(4600, 0f))
    }
}
