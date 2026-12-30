package cn.kindyear.kwatermarkcam.core.designsystem

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Damped response for a moving lens. Position is in segment widths, velocity in widths/s. Keep
 * velocity on retargeting, including when a finger interrupts a settling slide.
 */
internal class LensMotion(initial: Float) {
    private class Axis(var value: Float) {
        var speed = 0f

        fun reset(target: Float) {
            value = target
            speed = 0f
        }

        // Closed-form underdamped spring, integrated over the elapsed frame interval.
        fun move(target: Float, stiffness: Float, damping: Float, seconds: Float) {
            val decay = damping * .5f
            val frequency = sqrt(stiffness - decay * decay)
            val angle = seconds * frequency
            val fade = exp(-decay * seconds)
            val cos = kotlin.math.cos(angle)
            val sin = kotlin.math.sin(angle) / frequency
            val gap = value - target
            value = target + fade * (gap * cos + (speed + decay * gap) * sin)
            speed = fade * (speed * cos - (decay * speed + stiffness * gap) * sin)
        }
    }

    private val slide = Axis(initial)
    private val height = Axis(0f)
    private val strain = Axis(0f)
    val x
        get() = slide.value

    val lift
        get() = height.value.coerceIn(0f, 1f)

    val stretch
        get() = strain.value.coerceIn(-.08f, .21f)

    fun reset(target: Float, held: Boolean = false) {
        slide.reset(target)
        height.reset(if (held) 1f else 0f)
        strain.reset(0f)
    }

    /** Returns false once the layer can sleep. */
    fun advance(target: Float, held: Boolean, widthDp: Float, elapsed: Float): Boolean {
        val dt = elapsed.coerceIn(0f, .05f)
        val raised = held || abs(x - target) * widthDp > 32f
        val goal = if (raised) 1f else 0f
        if (held) slide.move(target, 500f, 39f, dt) else slide.move(target, 240.25f, 26.35f, dt)
        height.move(goal, 600f, 48f, dt)
        strain.move((abs(slide.speed) * widthDp * .000093f).coerceAtMost(.19f), 162f, 7.6f, dt)
        if (
            raised != held ||
                abs(target - x) * widthDp > .14f ||
                abs(slide.speed) * widthDp > 1f ||
                abs(goal - height.value) > .005f ||
                abs(height.speed) > .05f ||
                abs(strain.value) > .003f ||
                abs(strain.speed) > .04f
        )
            return true
        reset(target, held)
        return false
    }
}

/** Distance travelled by a critically damped page released with an initial velocity. */
internal fun pushFraction(progress: Float): Float {
    if (progress >= 1f) return 1f
    val t = progress.coerceAtLeast(0f) * .43f
    val travelled = 1f - (1f + 11.944f * t) * exp(-20.944f * t)
    return (travelled / .999247f).coerceIn(0f, 1f)
}
