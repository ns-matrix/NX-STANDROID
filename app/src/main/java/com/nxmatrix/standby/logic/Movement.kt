package com.nxmatrix.standby.logic

/** Require alternating ankle heights over several frames. This is a motion cue only. */
class Movement {
    private var sign = 0
    private var first = 0L
    private var last = 0L
    private var changes = 0
    private var until = 0L

    fun walking(now: Long, delta: Float?): Boolean {
        if (delta == null || now - last > 1050 || now - first > 3200) {
            changes = 0
            sign = 0
            first = now
            until = 0
            if (delta == null) return false
        }
        val next = when {
            delta > 0.11f -> 1
            delta < -0.11f -> -1
            else -> 0
        }
        if (next != 0 && next != sign && (sign == 0 || now - last >= 160)) {
            if (sign != 0) changes++
            sign = next
            last = now
            if (changes >= 3) until = now + 950
        }
        return now < until
    }
}
