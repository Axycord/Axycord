package com.discord.utilities.textprocessing.latex

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.util.LruCache
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import com.discord.plugins.PluginSettingsImpl
import com.discord.plugins.PluginRuntime
import com.discord.plugins.PluginUiRegistry
import com.discord.utilities.feature.FeatureFlags
import kotlin.math.roundToInt
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.WeakHashMap

private const val MATH_ORIGIN = "https://axycord-math.invalid/"
private const val MATH_PAGE = MATH_ORIGIN + "renderer.html"

internal data class EquationKey(
    val formula: Formula,
    val textColor: Int,
    val fontPx: Int,
    val maxWidth: Int
)

// One job per message view.
// A batch bounds layout work, never the number of formulas.
internal class EquationQueue {

    private class Job(
        view: TextView,
        val ranges: List<FormulaRange>,
        val width: Int
    ) {
        val ref = WeakReference(view)
        val text = view.text.toString()
        val color = view.currentTextColor
        val font = view.textSize.toInt().coerceIn(8, 100)

        var index = 0

        val ready = mutableListOf<Pair<FormulaRange, EquationSpan>>()
    }

    private data class Cached(val span: EquationSpan?)

    private val cache = LruCache<EquationKey, Cached>(48)

    private val jobs = java.util.ArrayDeque<Job>()

    fun cancel(view: TextView) {
        jobs.removeAll {
            it.ref.get() == null || it.ref.get() === view
        }
    }

    fun add(
        view: TextView,
        ranges: List<FormulaRange>,
        width: Int
    ) {
        jobs.addLast(Job(view, ranges, width))
    }

    fun complete(key: EquationKey, span: EquationSpan?) {
        cache.put(key, Cached(span))
    }

    // Only the next cache miss needs a WebView call.
    // Continue where we stopped on callback.
    fun next(): EquationKey? {
        while (jobs.isNotEmpty()) {
            val job = jobs.first
            val view = job.ref.get()
            val current = view?.text as? Spanned

            if (
                view == null ||
                current == null ||
                current.toString() != job.text
            ) {
                jobs.removeFirst()
                continue
            }

            while (job.index < job.ranges.size) {
                val range = job.ranges[job.index]

                val key = EquationKey(
                    range.formula,
                    job.color,
                    job.font,
                    job.width
                )

                val hit = cache.get(key)
                if (hit == null) {
                    applyReady(job, view, current)
                    return key
                }

                hit.span?.let {
                    job.ready.add(range to it)
                }

                job.index++

                if (job.index % 8 == 0) break
            }

            jobs.removeFirst()

            if (job.index < job.ranges.size) {
                jobs.addLast(job)
            }

            applyReady(job, view, current)
        }

        return null
    }

    private fun applyReady(job: Job, view: TextView, current: Spanned) {
        if (job.ready.isEmpty()) return
        // Keep the existing Drawee-backed emoji/mention spans attached when possible.
        val result = current as? Spannable ?: SpannableStringBuilder(current)
        for ((range, span) in job.ready) result.insertEquation(range, span)
        job.ready.clear()
        if (result !== current) view.text = result
        view.requestLayout()
        view.invalidate()
    }

    fun clear() {
        jobs.clear()
        cache.evictAll()
    }
}

internal object ChatLatex {

    private const val SUPERPLUGIN_ID = "mmaarij123.axycord.superplugin"
    private var superPluginSettings: PluginSettingsImpl? = null

    private val main by lazy(LazyThreadSafetyMode.NONE) { Handler(Looper.getMainLooper()) }

    private val queue = EquationQueue()

    private val bindings = WeakHashMap<TextView, Unit>()

    private var web: WebView? = null

    private var loaded = false

    private var busy = false

    private var failedAt = 0L

    fun unbind(view: TextView) {
        queue.cancel(view)
        if (bindings.remove(view) != null) strip(view)
    }

    fun bind(view: TextView, raw: String) {

        // Keep Axycord's spoiler behavior intact.
        // Math inside spoilers is left as code.
        if (
            !FeatureFlags.latexRendererEnabled() ||
            (failedAt != 0L && android.os.SystemClock.elapsedRealtime() - failedAt < 5_000L) ||
            raw.length > 8000 ||
            "||" in raw ||
            ('$' !in raw && '\\' !in raw)
        ) return

        val text = view.text as? Spanned ?: return

        val formulas = formulasIn(text)

        if (formulas.isEmpty() || superPluginRenders(view.context)) return
        android.util.Log.d("AxycordLatex", "Queued " + formulas.size + " equation(s)")

        bindings[view] = Unit

        val width = if (view.width > 0) {
            view.width
        } else {
            view.resources.displayMetrics.widthPixels
        }

        val maxWidth = (
            width -
                view.compoundPaddingLeft -
                view.compoundPaddingRight -
                (24 * view.resources.displayMetrics.density).roundToInt()
            ).coerceIn(32, 1600)

        queue.add(view, formulas, maxWidth)

        if (web == null) {
            try {
                start(view.context.applicationContext)
            } catch (_: RuntimeException) {
                unavailable()
            }
        }

        drain()
    }

    @Suppress("SetJavaScriptEnabled")
    private fun start(context: Context) {
        val assets = context.assets
        val renderer = WebView(context)

        web = renderer

        renderer.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            domStorageEnabled = false
        }

        renderer.webViewClient = object : WebViewClient() {

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse {

                val path = when (request.url.toString()) {

                    MATH_PAGE ->
                        "renderer.html" to "text/html"

                    MATH_ORIGIN + "tex-svg.js" ->
                        "tex-svg.js" to "application/javascript"

                    else -> null
                }

                if (path != null && request.method == "GET") {

                    val stream = runCatching {
                        assets.open(
                            "axycord-math/" + path.first
                        )
                    }.getOrNull()

                    if (stream != null) {
                        return WebResourceResponse(
                            path.second,
                            "UTF-8",
                            stream
                        )
                    }
                }

                return WebResourceResponse(
                    "text/plain",
                    "UTF-8",
                    403,
                    "Blocked",
                    emptyMap(),
                    ByteArrayInputStream(byteArrayOf())
                )
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (view === web) unavailable()
                return true
            }

            override fun onPageFinished(
                view: WebView,
                url: String
            ) {
                if (view === web && url == MATH_PAGE) {
                    loaded = true
                    android.util.Log.d("AxycordLatex", "Offline renderer page finished")
                    drain()
                }
            }
        }

        renderer.loadUrl(MATH_PAGE)

        main.postDelayed({
            if (renderer === web && !loaded) {
                unavailable()
            }
        }, 15000)
    }

    private fun drain() {
        val renderer = web ?: return

        if (busy || !loaded) return

        val key = queue.next() ?: return

        busy = true

        evaluate(renderer, key, 0)
    }

    private fun evaluate(
        renderer: WebView,
        key: EquationKey,
        retry: Int
    ) {
        val color = String.format(
            Locale.ROOT,
            "#%06x",
            key.textColor and 0xffffff
        )

        val js =
            "window.axycordRenderLatex ? window.axycordRenderLatex(" +
                JSONObject.quote(key.formula.tex) +
                "," +
                key.formula.display +
                "," +
                JSONObject.quote(color) +
                ") : 'WAIT'"

        renderer.evaluateJavascript(js) { raw ->

            if (renderer !== web) {
                return@evaluateJavascript
            }

            val result = runCatching {
                JSONTokener(raw ?: "null").nextValue() as? String
            }.getOrNull()

            if (result == "WAIT" && retry < 60) {
                main.postDelayed({
                    if (renderer === web) {
                        evaluate(renderer, key, retry + 1)
                    }
                }, 250)

                return@evaluateJavascript
            }

            if (result == "WAIT") {
                unavailable()
                return@evaluateJavascript
            }

            val span = result?.let {
                equationPicture(
                    it,
                    key.fontPx,
                    key.maxWidth
                )
            }

            android.util.Log.d("AxycordLatex", if (span != null) "Equation rendered" else "Equation could not be rendered")
            queue.complete(key, span)

            busy = false

            drain()
        }
    }

    private fun strip(view: TextView) {
        val current = view.text as? Spanned ?: return

        if (current is Spannable) current.removeEquations()
        else restoreEquationCode(current)?.let { view.text = it }
    }

    // The private plugin and built-in renderer can coexist without decorating the same view twice.
    private fun superPluginRenders(context: Context): Boolean {
        // SuperPlugin 4.4 has message decorators but no LaTeX implementation.
        // Its persisted 4.5 test preference can survive a downgrade, so it cannot claim the renderer.
        val plugin = PluginRuntime.manifest(SUPERPLUGIN_ID) ?: return false
        if (plugin.versionCode < 12) return false
        if (PluginUiRegistry.messageDecorators().none { it.owner == SUPERPLUGIN_ID }) return false
        val settings = superPluginSettings ?: PluginSettingsImpl(context.applicationContext, SUPERPLUGIN_ID)
            .also { superPluginSettings = it }
        return runCatching { settings.getBoolean("LATEX", false) }.getOrDefault(false)
    }

    private fun unavailable() {
        close()
        failedAt = android.os.SystemClock.elapsedRealtime()
    }

    fun close() {
        val renderer = web

        web = null

        main.removeCallbacksAndMessages(null)

        renderer?.destroy()

        loaded = false
        busy = false
        failedAt = 0L

        bindings.keys.toList().forEach(::strip)

        bindings.clear()

        queue.clear()
    }
}
