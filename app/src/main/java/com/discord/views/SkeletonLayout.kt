package com.discord.views

/** Cached once per drawable bounds change, independent of the animation frame. */
internal object SkeletonLayout {
    data class Bone(val x: Float, val y: Float, val width: Float, val height: Float, val radius: Float)

    fun bones(width: Float, height: Float, density: Float, rtl: Boolean = false): List<Bone> {
        if (width <= 0 || height <= 0 || density <= 0) return emptyList()
        val bones = ArrayList<Bone>()
        fun add(x: Float, y: Float, w: Float, h: Float, radius: Float = h / 2) {
            bones += Bone(if (rtl) width - x - w else x, y, w, h, radius)
        }
        if (width < 120 * density || height < 72 * density) {
            val line = minOf(8 * density, height * 0.18f)
            val gap = minOf(6 * density, height * 0.12f)
            val count = if (height >= 24 * density) 2 else 1
            val top = (height - count * line - (count - 1) * gap) / 2
            repeat(count) { index ->
                val w = width * if (index == 0) 0.8f else 0.56f
                add((width - w) / 2, top + index * (line + gap), w, line)
            }
        } else {
            val padding = minOf(16 * density, width * 0.08f, height * 0.1f)
            val count = ((height - 2 * padding) / (48 * density)).toInt().coerceIn(1, 4)
            val row = minOf(48 * density, (height - 2 * padding) / count)
            val avatar = minOf(32 * density, row * 0.8f)
            val textX = padding + avatar + 12 * density
            val textWidth = width - padding - textX
            repeat(count) { index ->
                val top = padding + index * row
                add(padding, top, avatar, avatar)
                add(textX, top + row * 0.08f, textWidth * (0.8f - index * 0.08f), row * 0.16f)
                add(textX, top + row * 0.44f, textWidth * 0.52f, row * 0.12f)
            }
        }
        return bones
    }
}
