package com.sham.updates

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.io.IOException

const val BACK = 0xFF0B1210.toInt()
const val CARD = 0xFF14211C.toInt()
const val GREEN = 0xFF149257.toInt()
const val RED = 0xFFB3261E.toInt()
const val SOFT = 0xFF9FB3AA.toInt()

fun Activity.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun Activity.shape(color: Int, radius: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
}

/** عمود قابل للتمرير بيعبّي الشاشة */
fun Activity.page(): LinearLayout {
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding(dp(20), dp(24), dp(20), dp(24))
    }
    setContentView(ScrollView(this).apply {
        setBackgroundColor(BACK)
        fitsSystemWindows = true
        isFillViewport = true
        addView(column)
    })
    return column
}

fun LinearLayout.add(view: View, top: Int = 12, width: Int = MATCH_PARENT) {
    val d = resources.displayMetrics.density
    addView(view, LinearLayout.LayoutParams(width, WRAP_CONTENT).apply {
        topMargin = (top * d).toInt()
        gravity = Gravity.CENTER_HORIZONTAL
    })
}

fun Activity.label(value: String, size: Float = 15f, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(color)
    gravity = Gravity.CENTER
    if (bold) typeface = Typeface.DEFAULT_BOLD
}

fun Activity.button(value: String, color: Int = GREEN, click: () -> Unit) = Button(this).apply {
    text = value
    textSize = 16f
    isAllCaps = false
    setTextColor(Color.WHITE)
    background = shape(color, 14)
    minimumHeight = dp(52)
    setOnClickListener { click() }
}

fun Activity.bar() = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
    max = 1000
    visibility = View.GONE
}

fun message(e: Throwable) = when (e) {
    is Failure -> e.message!!
    is IOException -> "ما في اتصال بالإنترنت، أو الشبكة ضعيفة"
    else -> "صار خطأ: ${e.message}"
}
