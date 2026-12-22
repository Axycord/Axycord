package com.discord.utilities.textprocessing.latex

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Picture
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import com.caverock.androidsvg.SVG
import com.discord.utilities.textprocessing.CodeCopySpan
import com.discord.utilities.textprocessing.spans.BlockBackgroundSpan
import com.discord.utilities.textprocessing.spans.TextBackgroundSpan
import kotlin.math.ceil
import kotlin.math.min

internal data class Formula(
    val tex: String,
    val display: Boolean
)

internal data class FormulaRange(
    val start: Int,
    val end: Int,
    val formula: Formula
)

private const val MAX_TEX = 700

internal fun parseFormula(input: String): Formula? {

    val value = input.trim()

    val (opening, closing, display) = when {

        value.startsWith("$$") ->
            Triple("$$", "$$", true)

        value.startsWith("$") ->
            Triple("$", "$", false)

        value.startsWith("\\(") ->
            Triple("\\(", "\\)", false)

        value.startsWith("\\[") ->
            Triple("\\[", "\\]", true)

        else -> return null
    }

    if (
        value.length <= opening.length + closing.length ||
        !value.endsWith(closing)
    ) return null

    val tex = value.substring(
        opening.length,
        value.length - closing.length
    ).trim()

    // A ReplacementSpan is a single text run.
    // Keep multiline source and non-math code intact.
    if (
        tex.isEmpty() ||
        tex.length > MAX_TEX ||
        '\n' in tex ||
        '\r' in tex ||
        '$' in tex ||
        tex.last() == '\\' ||
        tex.count { it == '{' } > 80
    ) return null

    // A bare currency amount is not math.
    if (
        opening == "$" &&
        tex.matches(Regex("[0-9,.]+"))
    ) return null

    return Formula(tex, display)
}

internal fun formulasIn(
    text: Spanned
): List<FormulaRange> {

    if (
        text.length > 8000 ||
        ('$' !in text && '\\' !in text)
    ) return emptyList()

    val out = ArrayList<FormulaRange>()

    val covered = BooleanArray(text.length)

    for (
        span in text.getSpans(
            0,
            text.length,
            Any::class.java
        )
    ) {

        if (
            span !is BlockBackgroundSpan &&
            span !is TextBackgroundSpan &&
            span !is CodeCopySpan
        ) continue

        var start = text.getSpanStart(span)

        var end = text.getSpanEnd(span)

        if (start < 0 || end > text.length) continue

        while (
            start < end &&
            text[start].isWhitespace()
        ) start++

        while (
            end > start &&
            text[end - 1].isWhitespace()
        ) end--

        if (
            end - start > MAX_TEX + 4 ||
            (start until end).any { covered[it] }
        ) continue

        val formula = parseFormula(
            text.subSequence(start, end).toString()
        ) ?: continue

        out.add(
            FormulaRange(
                start,
                end,
                formula
            )
        )

        covered.fill(true, start, end)
    }

    // Accept ordinary dollar-delimited math as well as math wrapped in Discord inline code.
    // Do not reinterpret unrelated code blocks, spoilers, or a bare dollar amount.
    val plainMath = Regex("""(?<![\\$])\$\$[^\r\n$]+\$\$(?![$])|(?<![\\$])\$[^\r\n$]+\$(?![$])""")
    for (match in plainMath.findAll(text)) {
        val start = match.range.first
        val end = match.range.last + 1
        if ((start until end).any { covered[it] }) continue
        if (text.getSpans(start, end, EquationSpan::class.java).isNotEmpty()) continue
        if (text.getSpans(start, end, CodeCopySpan::class.java).isNotEmpty()) continue
        if (text.getSpans(start, end, BlockBackgroundSpan::class.java).isNotEmpty()) continue
        val formula = parseFormula(match.value) ?: continue
        if (!formula.display && formula.tex.none { it in "\\^_+=-*/<>[]{}()" }) continue
        out.add(FormulaRange(start, end, formula))
        covered.fill(true, start, end)
    }
    return out.sortedBy(FormulaRange::start)
}

internal data class HiddenCodeBackground(
    val span: Any,
    val startOffset: Int,
    val endOffset: Int,
    val flags: Int
)

// Keep the code copy span and all non-formula styling.
// Hide only the background of the rendered code run.

internal fun renderEquation(
    text: Spanned,
    range: FormulaRange,
    span: EquationSpan
): Spanned =
    SpannableStringBuilder(text).apply {
        insertEquation(range, span)
    }

internal fun Spannable.insertEquation(
    range: FormulaRange,
    span: EquationSpan
) {
    val (start, end) = range

    val hidden = getSpans(
        start,
        end,
        Any::class.java
    ).mapNotNull { background ->

        if (
            background !is TextBackgroundSpan &&
            background !is BlockBackgroundSpan
        ) return@mapNotNull null

        val from = getSpanStart(background)

        val to = getSpanEnd(background)

        if (
            from < 0 ||
            from > start ||
            to < end ||
            to > length ||
            !(from until start).all {
                this[it].isWhitespace()
            } ||
            !(end until to).all {
                this[it].isWhitespace()
            }
        ) return@mapNotNull null

        val flags = getSpanFlags(background)

        removeSpan(background)

        HiddenCodeBackground(
            background,
            from - start,
            to - end,
            flags
        )
    }

    setSpan(
        span.copyForRange(hidden),
        start,
        end,
        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
    )
}

internal fun restoreEquationCode(
    text: Spanned
): Spanned? {

    if (text.getSpans(0, text.length, EquationSpan::class.java).isEmpty()) return null
    return SpannableStringBuilder(text).apply { removeEquations() }
}

internal fun Spannable.removeEquations() {
    for (span in getSpans(0, length, EquationSpan::class.java)) {
        val start = getSpanStart(span)
        val end = getSpanEnd(span)
        for (background in span.hiddenBackgrounds) {
            val from = start + background.startOffset
            val to = end + background.endOffset
            if (from >= 0 && to <= length && from < to) {
                setSpan(background.span, from, to, background.flags)
            }
        }
        removeSpan(span)
    }
}

internal class EquationSpan(
    private val picture: Picture,
    private val descent: Int,
    internal val hiddenBackgrounds: List<HiddenCodeBackground> =
        emptyList(),
) : ReplacementSpan() {

    fun copyForRange(
        hidden: List<HiddenCodeBackground> = emptyList()
    ) = EquationSpan(
        picture,
        descent,
        hidden
    )

    override fun getSize(
        paint: Paint,
        text: CharSequence?,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?
    ): Int {

        if (fm != null) {

            fm.ascent = min(
                fm.ascent,
                descent - picture.height
            )

            fm.descent = maxOf(
                fm.descent,
                descent
            )

            fm.top = min(
                fm.top,
                fm.ascent
            )

            fm.bottom = maxOf(
                fm.bottom,
                fm.descent
            )
        }

        return picture.width
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint
    ) {
        canvas.save()

        canvas.translate(
            x,
            (y + descent - picture.height).toFloat()
        )

        canvas.drawPicture(picture)

        canvas.restore()
    }
}

internal fun equationPicture(
    markup: String,
    fontPx: Int,
    maxWidth: Int
): EquationSpan? = runCatching {

    if (
        markup.length > 180_000 ||
        !markup.startsWith("<svg") ||
        "href=" in markup ||
        "<!DOCTYPE" in markup
    ) return null

    val svg = SVG.getFromString(markup)

    val box = svg.documentViewBox ?: return null

    if (
        !(box.width() > 0f && box.height() > 0f)
    ) return null

    val scale = min(
        fontPx / 1000f,
        min(
            maxWidth / box.width(),
            (fontPx * 5f) / box.height()
        )
    )

    val width = ceil(
        box.width() * scale
    ).toInt().coerceIn(1, maxWidth)

    val height = ceil(
        box.height() * scale
    ).toInt().coerceAtLeast(1)

    val descent = ceil(
        box.bottom.coerceAtLeast(0f) * scale
    ).toInt().coerceIn(0, height)

    svg.setDocumentWidth(width.toFloat())

    svg.setDocumentHeight(height.toFloat())

    EquationSpan(
        svg.renderToPicture(width, height),
        descent
    )

}.getOrNull()
