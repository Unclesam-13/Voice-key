package com.voicekey.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** 中间的光球：随声音起伏的流动波纹 + 渐变核心 + 图标。 */
class OrbView(ctx: Context) : View(ctx) {

    enum class State { IDLE, RECORDING, PROCESSING, SPEAKING }

    var state = State.IDLE
    /** 麦克风音量 0..1 */
    var level = 0f

    private var lv = 0f
    private var t = 0f
    private var cA = C.VIOLET
    private var cB = C.CYAN

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val base = min(w, h) * 0.24f

        t += 0.016f
        val target = when (state) {
            State.RECORDING -> 0.08f + level * 0.92f
            State.SPEAKING -> 0.25f + 0.35f * abs(sin(t * 5.3f)) * abs(sin(t * 1.9f + 1f))
            State.PROCESSING -> 0.18f
            State.IDLE -> 0.05f
        }
        lv += (target - lv) * 0.16f

        val (ta, tb) = when (state) {
            State.RECORDING -> C.PINK to C.VIOLET
            State.PROCESSING -> C.VIOLET to C.AMBER
            State.SPEAKING -> C.CYAN to C.GREEN
            State.IDLE -> C.VIOLET to C.CYAN
        }
        cA = lerpColor(cA, ta, 0.07f)
        cB = lerpColor(cB, tb, 0.07f)

        // 外层光晕
        val gr = base * (2.3f + lv * 0.4f)
        glow.shader = RadialGradient(
            cx, cy, gr,
            intArrayOf(withAlpha(cA, 0x70), withAlpha(cB, 0x26), 0),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, gr, glow)

        // 流动波纹
        val speed = if (state == State.PROCESSING) 2.6f else 1.3f
        for (i in 0 until 3) {
            path.reset()
            val amp = base * (0.035f + lv * 0.24f) * (1f - i * 0.2f)
            val rBase = base * (1.2f + i * 0.17f + lv * 0.12f)
            val steps = 96
            for (k in 0..steps) {
                val a = (k.toFloat() / steps) * 2f * PI.toFloat()
                val n = sin(a * 3f + t * speed * (1f + i * 0.35f) + i * 1.7f) +
                        0.5f * sin(a * 5f - t * speed * 1.4f + i)
                val r = rBase + n * amp
                val x = cx + cos(a) * r
                val y = cy + sin(a) * r
                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            ring.strokeWidth = context.dp(2.2f - i * 0.6f)
            ring.color = withAlpha(lerpColor(cA, cB, i / 2f), 210 - i * 60)
            canvas.drawPath(path, ring)
        }

        // 处理中：旋转的弧
        if (state == State.PROCESSING) {
            val ar = base * 1.06f
            rect.set(cx - ar, cy - ar, cx + ar, cy + ar)
            arc.strokeWidth = context.dp(3f)
            arc.color = withAlpha(0xFFFFFF, 200)
            canvas.drawArc(rect, (t * 260f) % 360f, 70f, false, arc)
            canvas.drawArc(rect, (t * 260f + 180f) % 360f, 30f, false, arc)
        }

        // 核心
        val coreR = base * (1f + lv * 0.08f + 0.018f * sin(t * 2f))
        fill.shader = LinearGradient(cx - coreR, cy - coreR, cx + coreR, cy + coreR, cA, cB, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, coreR, fill)
        shine.shader = RadialGradient(
            cx - coreR * 0.35f, cy - coreR * 0.45f, coreR * 0.9f,
            intArrayOf(0x55FFFFFF, 0), null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, coreR, shine)

        drawIcon(canvas, cx, cy, base * 0.42f)
        postInvalidateOnAnimation()
    }

    private fun drawIcon(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        when (state) {
            State.RECORDING -> {
                // 停止方块
                icon.style = Paint.Style.FILL
                val half = s * 0.38f
                rect.set(cx - half, cy - half, cx + half, cy + half)
                canvas.drawRoundRect(rect, s * 0.14f, s * 0.14f, icon)
            }
            State.SPEAKING -> {
                // 跳动的声波条
                icon.style = Paint.Style.FILL
                val bw = s * 0.16f
                for (i in 0 until 4) {
                    val hgt = s * (0.3f + 0.6f * abs(sin(t * 6f + i * 1.3f)))
                    val x = cx + (i - 1.5f) * bw * 1.9f
                    rect.set(x - bw / 2, cy - hgt / 2, x + bw / 2, cy + hgt / 2)
                    canvas.drawRoundRect(rect, bw / 2, bw / 2, icon)
                }
            }
            else -> {
                // 麦克风
                icon.style = Paint.Style.FILL
                rect.set(cx - s * 0.24f, cy - s * 0.72f, cx + s * 0.24f, cy + s * 0.12f)
                canvas.drawRoundRect(rect, s * 0.24f, s * 0.24f, icon)
                icon.style = Paint.Style.STROKE
                icon.strokeWidth = s * 0.1f
                rect.set(cx - s * 0.46f, cy - s * 0.42f, cx + s * 0.46f, cy + s * 0.36f)
                canvas.drawArc(rect, 0f, 180f, false, icon)
                canvas.drawLine(cx, cy + s * 0.36f, cx, cy + s * 0.62f, icon)
                canvas.drawLine(cx - s * 0.24f, cy + s * 0.64f, cx + s * 0.24f, cy + s * 0.64f, icon)
            }
        }
    }
}
