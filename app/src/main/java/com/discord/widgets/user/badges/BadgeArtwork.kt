package com.discord.widgets.user.badges

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.widget.ImageView
import com.caverock.androidsvg.SVG
import com.discord.R
import com.discord.api.user.DirectoryBadge
import com.discord.utilities.images.MGImages
import com.discord.views.VitoImageView
import com.facebook.drawee.controller.BaseControllerListener
import com.facebook.drawee.drawable.ScalingUtils
import com.facebook.imagepipeline.image.ImageInfo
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
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            svg.renderToCanvas(Canvas(bitmap), RectF(0f, 0f, size.toFloat(), size.toFloat()))
            return bitmap
        } catch (e: Exception) {
            bitmap.recycle()
            throw e
        }
    }

    private fun uri(url: String): URI? = runCatching { URI(url) }.getOrNull()
}

/** Walks the detail candidate list on load/decode errors; old requests cannot replace newer art. */
internal class BadgeArtwork(private val view: VitoImageView) {
    private var binding: Pair<List<String>, Int>? = null
    private var requestId = 0
    private val svg = SerialSubscription()

    init {
        // This is the artwork for a badge the user explicitly opened, not chat media.
        view.dataSaverExempt = true
        // Tiny profile PNGs are not hero assets. Fresco must not magnify their pixels.
        view.hierarchy.setActualImageScaleType(ScalingUtils.ScaleType.CENTER_INSIDE)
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
            view.release()
            view.setActualImageResource(if (fallback != 0) fallback else R.drawable.ic_help_24dp)
        } else if (url.startsWith("res:///")) {
            val drawable = url.substringAfterLast('/').toIntOrNull()
            if (drawable == null || drawable == 0) {
                show(urls, index + 1, fallback, id)
                return
            }
            view.release()
            view.setActualImageResource(drawable)
        } else if (BadgeArtworkSvg.hasSvgPath(url)) {
            if (!BadgeArtworkSvg.allows(url)) {
                show(urls, index + 1, fallback, id)
                return
            }
            // Drop the previous Fresco source before swapping in the generated drawable.
            view.release()
            view.setActualImageResource(if (fallback != 0) fallback else R.drawable.ic_help_24dp)
            val size = view.layoutParams.width.coerceIn(128, 768)
            svg.set(Observable.fromCallable { BadgeArtworkSvg.load(url, size) }
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ bitmap ->
                    if (id == requestId) view.setImageDrawable(BitmapDrawable(view.resources, bitmap))
                    else bitmap.recycle()
                }, { show(urls, index + 1, fallback, id) }))
        } else {
            MGImages.setImage(view, listOf(url), useSmallCache = true, autoPlayAnimations = false,
                controllerListener = object : BaseControllerListener<ImageInfo>() {
                    override fun onFailure(request: String?, throwable: Throwable?) {
                        // Avoid reentering Fresco while it is dispatching a failed request.
                        view.post { show(urls, index + 1, fallback, id) }
                    }
                })
        }
    }

    fun dispose() {
        requestId++
        svg.unsubscribe()
        view.release()
    }
}
