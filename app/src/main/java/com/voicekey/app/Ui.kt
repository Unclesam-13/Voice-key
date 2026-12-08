package com.voicekey.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.TextView
import kotlin.math.roundToInt

/** 配色 */
object C {
    val BG = 0xFF0B0D17.toInt()
    val TEXT = 0xFFF4F5FA.toInt()
    val SUB = 0xFF9AA0B4.toInt()
    val DIM = 0xFF6B7088.toInt()
    val VIOLET = 0xFF8B6CFF.toInt()
    val INDIGO = 0xFF5B5BF7.toInt()
    val CYAN = 0xFF22D3EE.toInt()
    val BLUE = 0xFF3B82F6.toInt()
    val PINK = 0xFFFF5C8A.toInt()
    val AMBER = 0xFFFFB547.toInt()
    val GREEN = 0xFF34D399.toInt()
    val RED = 0xFFFF7A7A.toInt()
    val GLASS = 0x14FFFFFF
    val GLASS_STRONG = 0x22FFFFFF
    val STROKE = 0x1FFFFFFF
}

fun Context.dp(v: Float): Float = v * resources.displayMetrics.density
fun Context.px(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

fun withAlpha(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

fun lerpColor(a: Int, b: Int, f: Float): Int {
    fun ch(x: Int, s: Int) = (x shr s) and 0xFF
    fun mix(s: Int) = (ch(a, s) + (ch(b, s) - ch(a, s)) * f).roundToInt().coerceIn(0, 255) shl s
    return mix(24) or mix(16) or mix(8) or mix(0)
}

fun Context.roundRect(fill: Int, radiusDp: Float, stroke: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        cornerRadius = dp(radiusDp)
        setColor(fill)
        if (stroke != 0) setStroke(px(1), stroke)
    }

fun Context.gradient(colors: IntArray, radiusDp: Float): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply { cornerRadius = dp(radiusDp) }

fun Context.ripple(content: Drawable, radiusDp: Float): Drawable =
    RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, roundRect(0xFFFFFFFF.toInt(), radiusDp))

fun Context.pillBg(selected: Boolean): Drawable =
    ripple(
        if (selected) gradient(intArrayOf(C.VIOLET, C.INDIGO), 100f) else roundRect(C.GLASS, 100f, C.STROKE),
        100f
    )

fun Context.label(text: CharSequence, sizeSp: Float, color: Int = C.TEXT, medium: Boolean = false): TextView =
    TextView(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    }

fun Context.pill(text: String, selected: Boolean = false, sizeSp: Float = 14f): TextView =
    label(text, sizeSp, C.TEXT, medium = true).apply {
        gravity = Gravity.CENTER
        setPadding(px(16), px(9), px(16), px(9))
        background = pillBg(selected)
        isClickable = true
        springy()
    }

fun Context.styledEdit(value: String, hint: String = "", multi: Boolean = false, secret: Boolean = false): EditText =
    EditText(this).apply {
        setText(value)
        this.hint = hint
        textSize = 15f
        setTextColor(C.TEXT)
        setHintTextColor(C.DIM)
        background = roundRect(0x12FFFFFF, 14f, C.STROKE)
        setPadding(px(14), px(12), px(14), px(12))
        inputType = when {
            secret -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            multi -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        if (multi) {
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
        }
    }

/** 按下时轻微缩小、松开时弹回，给按钮一点"弹性" */
fun View.springy() {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(110)
                    .setInterpolator(DecelerateInterpolator()).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(260)
                    .setInterpolator(OvershootInterpolator(3f)).start()
        }
        false
    }
}

/** 从下方淡入 */
fun View.enter(delayMs: Long = 0, distanceDp: Float = 24f) {
    alpha = 0f
    translationY = context.dp(distanceDp)
    animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(480)
        .setInterpolator(DecelerateInterpolator(2.2f)).start()
}
