package com.sona.audiorecorder

import android.content.Context
import android.util.TypedValue
import com.google.android.material.color.MaterialColors

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

/** Resolve a Material theme colour attribute (e.g. R.attr.colorPrimary) for this context. */
fun Context.themeColor(attr: Int, fallback: Int = 0): Int = MaterialColors.getColor(this, attr, fallback)

fun Context.selectableBorderlessRes(): Int {
    val tv = TypedValue()
    theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
    return tv.resourceId
}

fun formatElapsed(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}
