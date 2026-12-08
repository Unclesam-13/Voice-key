package com.voicekey.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** 缓慢流动的彩色光斑背景。energy（0..1）越大，流动越快越亮。 */
class FlowBackgroundView(ctx: Context) : View(ctx) {

    var energy = 0f
    private var e = 0f
    private var t = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val colors = intArrayOf(C.VIOLET, C.CYAN, C.BLUE)
    private var targets = colors.copyOf()

    // 每个光斑：基准位置 x,y、x/y 方向速度、相位
    private val blobs = arrayOf(
        floatArrayOf(0.15f, 0.12f, 0.9f, 0.7f, 0f),
        floatArrayOf(0.90f, 0.42f, 0.6f, 1.1f, 2.1f),
        floatArrayOf(0.30f, 0.92f, 1.2f, 0.8f, 4.2f),
    )

    fun setMood(state: OrbView.State) {
        targets = when (state) {
            OrbView.State.RECORDING -> intArrayOf(C.PINK, C.VIOLET, C.AMBER)
            OrbView.State.PROCESSING -> intArrayOf(C.VIOLET, C.AMBER, C.INDIGO)
            OrbView.State.SPEAKING -> intArrayOf(C.CYAN, C.GREEN, C.VIOLET)
            OrbView.State.IDLE -> intArrayOf(C.VIOLET, C.CYAN, C.BLUE)
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(C.BG)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        e += (energy - e) * 0.08f
        t += 0.005f * (1f + e * 4f)
        for (i in colors.indices) colors[i] = lerpColor(colors[i], targets[i], 0.03f)

        val r = max(w, h) * (0.62f + 0.18f * e)
        for (i in blobs.indices) {
            val b = blobs[i]
            val cx = w * (b[0] + 0.22f * sin(t * b[2] + b[4]))
            val cy = h * (b[1] + 0.14f * cos(t * b[3] + b[4]))
            val alpha = (64 + e * 70).toInt()
            paint.shader = RadialGradient(
                cx, cy, r,
                intArrayOf(withAlpha(colors[i], alpha), withAlpha(colors[i], alpha / 4), 0),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, paint)
        }
        postInvalidateOnAnimation()
    }
}
