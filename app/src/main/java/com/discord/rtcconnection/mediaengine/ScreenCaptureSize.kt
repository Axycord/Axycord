package com.discord.rtcconnection.mediaengine

import kotlin.math.roundToInt

/** Preserve the measured aspect ratio and keep each encoder dimension at least one macroblock. */
internal fun screenCaptureSize(width: Int, height: Int, longestSide: Int): Pair<Int, Int>? {
    if (width <= 0 || height <= 0 || longestSide <= 0) return null
    val scale = longestSide.toDouble() / maxOf(width, height)
    fun dimension(pixels: Int) = (pixels * scale / 16).roundToInt().coerceIn(1, Int.MAX_VALUE / 16) * 16
    return dimension(width) to dimension(height)
}
