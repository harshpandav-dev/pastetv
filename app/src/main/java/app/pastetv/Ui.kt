package app.pastetv

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.widget.TextView

fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

/** A rounded button that turns white while it is selected (keyboard) or focused (setup screen). */
fun Context.button(label: CharSequence, size: Float, fill: Int = R.color.key) = TextView(this).apply {
    val active = arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf(android.R.attr.state_focused))
    fun shape(color: Int) = GradientDrawable().apply {
        cornerRadius = dp(10).toFloat()
        setColor(getColor(color))
    }
    text = label
    textSize = size
    background = StateListDrawable().apply {
        active.forEach { addState(it, shape(R.color.text)) }
        addState(intArrayOf(), shape(fill))
    }
    setTextColor(
        ColorStateList(active + intArrayOf(), intArrayOf(getColor(R.color.on_focus), getColor(R.color.on_focus), getColor(R.color.text))),
    )
}

fun Context.label(value: CharSequence, size: Float, color: Int = R.color.text) = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(getColor(color))
}

fun View.centerX(): Int = IntArray(2).also(::getLocationInWindow)[0] + width / 2
fun View.centerY(): Int = IntArray(2).also(::getLocationInWindow)[1] + height / 2
