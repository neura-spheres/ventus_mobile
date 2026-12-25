package com.ardia.android.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import com.ardia.design.ArdiaSpring
import com.ardia.design.ArdiaTween
import com.ardia.design.SwiftEasing
import kotlin.math.abs
import kotlin.math.sqrt

internal object BrowserMotion {
    /** Keeps the bar right behind a finger that scrolls. A fling that takes it all the way in one frame still shows it move. */
    val follow = ArdiaSpring(response = 0.14f, dampingFraction = 1f)

    /** Lands the bar on either end: quick, with a little give in the glass. */
    val land = ArdiaSpring(response = 0.26f, dampingFraction = 0.78f)
    val morph = ArdiaSpring(response = 0.42f, dampingFraction = 1f)
    val settle = ArdiaSpring(response = 0.34f, dampingFraction = 1f)
    val snap = ArdiaSpring(response = 0.2f, dampingFraction = 1f)
    val reveal = ArdiaTween(320, CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f))
    val fade = ArdiaTween(150, SwiftEasing.easeOut)

    fun returnSpec(reduceMotion: Boolean): AnimationSpec<Float> =
        if (reduceMotion) fade.spec() else snap.spec(visibilityThreshold = 0.5f)

    fun landingVelocity(velocity: Float, remaining: Float, stiffness: Float): Float {
        if (!velocity.isFinite() || remaining == 0f) return 0f
        if (velocity * remaining < 0f) return velocity
        val limit = sqrt(stiffness) * abs(remaining)
        return velocity.coerceIn(-limit, limit)
    }
}
