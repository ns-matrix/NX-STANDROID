package com.nxmatrix.standby.logic

import kotlin.math.abs
import kotlin.math.sign

/** Require a steady neutral pose, deliberate tilt, then a return to centre. */
class HeadGesture {
    private var person: Int? = null
    private var neutral = -1L
    private var start = -1L
    private var side = 0f
    private var last = -1L
    private var cooldown = 0L
    var progress = 0f
        private set

    fun reset() {
        person = null
        neutral = -1
        start = -1
        progress = 0f
    }

    fun update(now: Long, id: Int?, roll: Float): Boolean {
        if (id != person || now - last > 450 || id == null || now < cooldown) reset()
        if (id == null || now < cooldown) return false
        last = now
        person = id
        val angle = abs(roll)
        if (angle < 10) {
            val trigger = progress >= 1f && now - start <= 2500
            if (trigger) {
                reset()
                cooldown = now + 2500
            } else {
                if (neutral < 0 || start >= 0) neutral = now
                start = -1
                progress = 0f
            }
            return trigger
        }
        if (neutral < 0 || now - neutral < 400 || angle > 55) {
            reset()
        } else if (start < 0) {
            if (angle >= 22) {
                start = now
                side = roll.sign
            }
        } else if (roll.sign != side || now - start > 2500 || (angle < 17 && progress < 1f)) {
            reset()
        } else if (angle >= 17) {
            progress = ((now - start) / 850f).coerceAtMost(1f)
        }
        return false
    }
}
