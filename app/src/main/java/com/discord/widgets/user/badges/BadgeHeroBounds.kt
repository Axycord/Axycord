package com.discord.widgets.user.badges

/** Hero-only geometry. Badge tiles and tier icons retain their original layout. */
internal object BadgeHeroBounds {
    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }
    data class Placement(val left: Float, val top: Float, val right: Float, val bottom: Float)

    fun visible(width: Int, height: Int, readRow: (Int, IntArray) -> Unit): Bounds? {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        val pixels = IntArray(width)
        for (y in 0 until height) {
            readRow(y, pixels)
            for (x in 0 until width) {
                if (pixels[x] ushr 24 == 0) continue
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x)
                bottom = y
            }
        }
        return if (right < left) null else Bounds(left, top, right + 1, bottom + 1)
    }

    fun fit(bounds: Bounds, size: Int, scalable: Boolean): Placement {
        val available = size * .9f
        val fit = available / maxOf(bounds.width, bounds.height)
        val scale = if (scalable) fit else minOf(1f, fit)
        val width = bounds.width * scale
        val height = bounds.height * scale
        return Placement((size - width) / 2, (size - height) / 2, (size + width) / 2, (size + height) / 2)
    }
}
