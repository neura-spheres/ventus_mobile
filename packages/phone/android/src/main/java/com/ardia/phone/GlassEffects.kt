package com.ardia.phone

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi

/** The lens and the lit rim of [LiquidGlassShaders], for one rounded shape at a time. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class GlassEffects {
    private val lens by lazy { GlassShaders.lens.attempt(LiquidGlassShaders::lens) }
    private val rim by lazy { GlassShaders.rim.attempt(LiquidGlassShaders::rim) }
    private val bound = LensBound()

    /** How far outside the shape the lens can look, in pixels. */
    fun reach(width: Int, height: Int, density: Float): Float = bound.measure(width, height, density).shiftDp * density

    /** Bends what is behind the shape, which starts at [margin] in a picture drawn at [scale] of full size. */
    fun lens(width: Int, height: Int, margin: Int, radius: Float, density: Float, scale: Float, saturation: Float): RenderEffect? {
        val shader = lens ?: return null
        bound.measure(width, height, density)
        val box = LiquidGlassRules.stripLens(margin, margin, width, height, 1f / scale, radius, density, bound.bezelDp, bound.shiftDp)
        val field = LiquidGlassRules.lensField(listOf(box), density, 1f / scale, saturation) ?: return null
        return LiquidGlassShaders.lensEffect(LiquidGlassShaders.apply(shader, field))
    }

    fun rim(width: Int, height: Int, radius: Float, density: Float, dark: Boolean): RuntimeShader? =
        rim?.also { LiquidGlassShaders.apply(it, LiquidGlassRules.rim(width, height, radius, density, dark)) }
}
