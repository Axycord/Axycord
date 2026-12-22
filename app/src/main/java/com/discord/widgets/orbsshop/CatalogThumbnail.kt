package com.discord.widgets.orbsshop

import android.content.Context
import android.view.View
import android.widget.ImageView
import com.discord.views.VitoImageView

/** Catalog thumbnails are static, sized to their tile, and released when the row leaves the window.
 * Full detail previews continue to use their own animation lifecycle.
 */
internal open class CatalogThumbnail(
    context: Context, url: String?, allowResource: Boolean = false,
) : VitoImageView(context) {
    private val source = url?.takeIf { isDiscordArtwork(it) || (allowResource && it.startsWith("asset://asset/images/default_avatar_")) }
    private var requestedWidth = 0
    private var requestedHeight = 0

    init {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        scaleType = ImageView.ScaleType.FIT_CENTER
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestThumbnail()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        requestThumbnail()
    }

    override fun onDetachedFromWindow() {
        if (requestedWidth != 0) clearThumbnail()
        requestedWidth = 0
        requestedHeight = 0
        super.onDetachedFromWindow()
    }

    private fun requestThumbnail() {
        val url = source ?: return
        if (!isAttachedToWindow || width <= 0 || height <= 0 ||
            (width == requestedWidth && height == requestedHeight)) return
        requestedWidth = width
        requestedHeight = height
        loadThumbnail(url, width, height)
    }

    protected open fun loadThumbnail(url: String, width: Int, height: Int) {
        show(listOf(url), width = width, height = height, autoPlay = false)
    }

    protected open fun clearThumbnail() = release()
}
