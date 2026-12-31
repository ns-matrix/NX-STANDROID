package com.nxmatrix.standby.logic

/** Horizontal wrist position relative to the face, measured in face widths. */
class Wave {
    private var start = 0L
    private var last = 0L
    private var anchor = 0f
    private var direction = 0
    private var turns = 0
    private var hand = -1
    private var cooldown = 0L

    fun sample(now: Long, side: Int, x: Float): Boolean {
        if (now < cooldown) return false
        if (side < 0 || side != hand || now - last > 750 || now - start > 2900) {
            hand = side
            start = now
            last = now
            anchor = x
            direction = 0
            turns = 0
            return false
        }
        last = now
        val delta = x - anchor
        if (direction * delta > 0) anchor = x
        if (kotlin.math.abs(delta) < 0.30f) return false
        val next = if (delta > 0) 1 else -1
        if (direction != 0 && direction != next) turns++
        direction = next
        anchor = x
        if (turns < 2 || now - start < 280) return false
        hand = -1
        cooldown = now + 5000
        return true
    }
}
