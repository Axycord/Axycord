package com.discord.widgets.user.badges

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.widget.ImageView
import com.caverock.androidsvg.SVG
import com.discord.R
import com.discord.api.user.DirectoryBadge
import androidx.core.content.ContextCompat
import com.discord.views.VitoImageView
import com.facebook.cache.common.CacheKey
import com.facebook.cache.common.SimpleCacheKey
import com.facebook.common.references.CloseableReference
import com.facebook.drawee.drawable.ScalingUtils
import com.facebook.fresco.vito.listener.BaseImageListener
import com.facebook.fresco.vito.source.ImageSourceProvider
import com.facebook.imagepipeline.bitmaps.PlatformBitmapFactory
import com.facebook.imagepipeline.common.ImageDecodeOptions
import com.facebook.imagepipeline.request.BasePostprocessor
import com.facebook.imagepipeline.request.ImageRequest
import rx.Observable
import rx.android.schedulers.AndroidSchedulers
import rx.schedulers.Schedulers
import rx.subscriptions.SerialSubscription
import rx.subscriptions.Subscriptions
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Detail artwork is independent of the small profile/tier icons. */
internal fun badgeArtworkUrls(badge: DirectoryBadge?, profileIcon: String?, badgeId: Int? = badge?.badgeId): List<String> {
    val tier = badge?.displayTier
    val simple = listOf(tier?.simpleIconUrl, badge?.simpleIconUrl)
    val crispFallback = when (badgeId) {
        5 -> "https://discord.com/assets/efcc751513ec434ea4275ecda4f61136.svg"
        14 -> "res:///${R.drawable.ic_badge_detail_quests}"
        16 -> "https://cdn.discordapp.com/assets/content/615334270467aa3d5adc86cc67efee89f8380a87b945a96e89ec2eb37c27993d.png"
        else -> null
    }
    return (listOf(tier?.complexIconStaticUrl, tier?.complexIconAnimatedUrl,
        badge?.complexIconStaticUrl, badge?.complexIconAnimatedUrl) +
        simple.filterNotNull().filter(BadgeArtworkSvg::hasSvgPath) +
        listOf(crispFallback) + simple +
        listOf(tier?.simpleIconRasterUrl, badge?.simpleIconRasterUrl, profileIcon))
        .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.distinct()
}

internal object BadgeArtworkSvg {
    private const val MAX_BYTES = 2 * 1024 * 1024
    private val discordHosts = setOf("cdn.discordapp.com", "media.discordapp.net", "discord.com")

    fun hasSvgPath(url: String): Boolean =
        uri(url)?.path?.endsWith(".svg", ignoreCase = true) == true

    fun allows(url: String): Boolean = uri(url)?.let {
        it.scheme.equals("https", ignoreCase = true) && it.host?.lowercase() in discordHosts &&
            it.userInfo == null && (it.port == -1 || it.port == 443)
    } == true

    fun validate(svg: String) {
        // Badge media is self-contained; never give the XML parser an external entity or DTD.
        require(!svg.contains("<!DOCTYPE", ignoreCase = true) && !svg.contains("<!ENTITY", ignoreCase = true))
    }

    fun load(url: String, size: Int): Bitmap {
        require(allows(url))
        val connection = (URL(url).openConnection() as HttpsURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 6_000
            instanceFollowRedirects = false
        }
        val contents = try {
            require(connection.responseCode == 200 && connection.contentLength <= MAX_BYTES)
            connection.inputStream.use { stream ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= MAX_BYTES)
                    output.write(buffer, 0, count)
                }
                output.toByteArray().toString(Charsets.UTF_8)
            }
        } finally {
            connection.disconnect()
        }
        validate(contents)
        val svg = SVG.getFromString(contents)
        // Explicitly render at hero resolution: the provided SVG can declare a 24px document.
        val renderSize = (size * 2).coerceAtMost(1024)
        val box = svg.documentViewBox
        val intrinsicWidth = box?.width() ?: svg.documentWidth
        val intrinsicHeight = box?.height() ?: svg.documentHeight
        if (box == null && intrinsicWidth > 0 && intrinsicHeight > 0) {
            svg.setDocumentViewBox(0f, 0f, intrinsicWidth, intrinsicHeight)
        }
        val aspect = (intrinsicWidth / intrinsicHeight).takeIf { it.isFinite() && it > 0 } ?: 1f
        val width = if (aspect > 1f) renderSize.toFloat() else (renderSize * aspect).coerceAtLeast(1f)
        val height = if (aspect < 1f) renderSize.toFloat() else (renderSize / aspect).coerceAtLeast(1f)
        svg.documentWidth = width
        svg.documentHeight = height
        val canvas = Bitmap.createBitmap(renderSize, renderSize, Bitmap.Config.ARGB_8888)
        try {
            svg.renderToCanvas(Canvas(canvas), RectF(0f, 0f, width, height))
            return normalizedBadgeHero(canvas, size, scalable = true)
        } finally {
            canvas.recycle()
        }
    }

    private fun uri(url: String): URI? = runCatching { URI(url) }.getOrNull()
}

private fun drawBadgeHero(source: Bitmap, output: Bitmap, scalable: Boolean) {
    val w = source.width
    val h = source.height
    val bounds = if (!source.hasAlpha()) BadgeHeroBounds.Bounds(0, 0, w, h) else requireNotNull(
        BadgeHeroBounds.visible(w, h) { y, pixels -> source.getPixels(pixels, 0, w, 0, y, w, 1) })
    val fit = BadgeHeroBounds.fit(bounds, output.width, scalable)
    output.eraseColor(0)
    Canvas(output).drawBitmap(source, Rect(bounds.left, bounds.top, bounds.right, bounds.bottom),
        RectF(fit.left, fit.top, fit.right, fit.bottom), Paint(Paint.FILTER_BITMAP_FLAG))
}

private fun normalizedBadgeHero(source: Bitmap, size: Int, scalable: Boolean): Bitmap {
    val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    try {
        drawBadgeHero(source, output, scalable)
        return output
    } catch (error: Exception) {
        output.recycle()
        throw error
    }
}

private class BadgeHeroPostprocessor(private val size: Int) : BasePostprocessor() {
    override fun getName() = "BadgeHeroCentered"
    override fun getPostprocessorCacheKey(): CacheKey = SimpleCacheKey("BadgeHeroCentered:$size")

    override fun process(sourceBitmap: Bitmap, bitmapFactory: PlatformBitmapFactory): CloseableReference<Bitmap> {
        val output = bitmapFactory.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            drawBadgeHero(sourceBitmap, output.get(), scalable = false)
            return output
        } catch (error: Exception) {
            output.close()
            throw error
        }
    }
}

/** Walks the detail candidate list on load/decode errors; old requests cannot replace newer art. */
internal class BadgeArtwork(private val view: VitoImageView) {
    private var binding: Pair<List<String>, Int>? = null
    private var requestId = 0
    private val svg = SerialSubscription()
    private val initialOptions = view.imageOptions

    init {
        // This is the artwork for a badge the user explicitly opened, not chat media.
        view.dataSaverExempt = true
        view.hierarchy.setActualImageScaleType(ScalingUtils.ScaleType.FIT_CENTER)
        view.scaleType = ImageView.ScaleType.FIT_CENTER
    }

    fun bind(urls: List<String>, fallback: Int) {
        val next = urls to fallback
        if (binding == next) return
        binding = next
        val id = ++requestId
        svg.set(Subscriptions.empty())
        show(urls, 0, fallback, id)
    }

    private fun show(urls: List<String>, index: Int, fallback: Int, id: Int) {
        if (id != requestId) return
        val url = urls.getOrNull(index)
        if (url == null) {
            showLocal(fallback)
        } else if (url.startsWith("res:///")) {
            val drawable = url.substringAfterLast('/').toIntOrNull()
            if (drawable == null || drawable == 0) {
                show(urls, index + 1, fallback, id)
                return
            }
            showLocal(drawable)
        } else if (BadgeArtworkSvg.hasSvgPath(url)) {
            if (!BadgeArtworkSvg.allows(url)) {
                show(urls, index + 1, fallback, id)
                return
            }
            // Drop the previous Fresco source before swapping in the generated drawable.
            showLocal(fallback)
            val size = heroSize()
            svg.set(Observable.fromCallable { BadgeArtworkSvg.load(url, size) }
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ bitmap ->
                    if (id == requestId) {
                        view.scaleType = ImageView.ScaleType.FIT_CENTER
                        view.setImageDrawable(BitmapDrawable(view.resources, bitmap))
                    } else bitmap.recycle()
                }, { show(urls, index + 1, fallback, id) }))
        } else {
            view.scaleType = ImageView.ScaleType.FIT_CENTER
            val options = initialOptions.extend()
                .cacheChoice(ImageRequest.CacheChoice.SMALL)
                .imageDecodeOptions(ImageDecodeOptions.newBuilder().setForceStaticImage(true)
                    .setBitmapConfig(Bitmap.Config.ARGB_8888).setMaxDimensionPx(1536).build())
                .postprocess(BadgeHeroPostprocessor(heroSize()))
                .autoPlay(false)
                .build()
            view.show(ImageSourceProvider.forUri(url), options, object : BaseImageListener() {
                override fun onFailure(request: Long, error: android.graphics.drawable.Drawable?, throwable: Throwable?) {
                    // Avoid reentering Fresco while it is dispatching a failed request.
                    view.post { show(urls, index + 1, fallback, id) }
                }
            })
        }
    }

    private fun heroSize() = view.layoutParams.width.coerceIn(128, 768)

    private fun showLocal(resource: Int) {
        view.release()
        if (resource == 0 || resource == R.drawable.ic_help_24dp) {
            view.scaleType = ImageView.ScaleType.CENTER_INSIDE
            view.setActualImageResource(R.drawable.ic_help_24dp)
            return
        }
        view.scaleType = ImageView.ScaleType.FIT_CENTER
        val size = heroSize()
        val image = ContextCompat.getDrawable(view.context, resource) ?: return
        if (image is BitmapDrawable) {
            try {
                view.setImageDrawable(BitmapDrawable(view.resources, normalizedBadgeHero(image.bitmap, size, scalable = false)))
            } catch (_: Exception) {
                view.setActualImageResource(resource)
            }
            return
        }
        val width = image.intrinsicWidth.coerceAtLeast(1)
        val height = image.intrinsicHeight.coerceAtLeast(1)
        val scale = (size * 2).coerceAtMost(1024).toFloat() / maxOf(width, height)
        val source = Bitmap.createBitmap((width * scale).toInt().coerceAtLeast(1),
            (height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            image.setBounds(0, 0, source.width, source.height)
            image.draw(Canvas(source))
            view.setImageDrawable(BitmapDrawable(view.resources, normalizedBadgeHero(source, size, scalable = true)))
        } catch (_: Exception) {
            view.setActualImageResource(resource)
        } finally {
            source.recycle()
        }
    }

    fun dispose() {
        requestId++
        svg.unsubscribe()
        view.release()
    }
}
