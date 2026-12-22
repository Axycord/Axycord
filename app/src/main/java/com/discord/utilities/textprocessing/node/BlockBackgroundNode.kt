package com.discord.utilities.textprocessing.node

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import android.text.style.ForegroundColorSpan
import androidx.core.graphics.ColorUtils
import com.discord.R
import com.discord.simpleast.code.CodeNode
import com.discord.simpleast.core.node.Node
import com.discord.utilities.color.ColorCompat
import com.discord.utilities.textprocessing.CodeCopySpan
import com.discord.utilities.textprocessing.CodeSyntaxHighlighter
import com.discord.utilities.feature.FeatureFlags
import com.discord.utilities.textprocessing.dpToPixels
import com.discord.utilities.textprocessing.spans.BlockBackgroundSpan
import com.discord.utilities.textprocessing.spans.VerticalPaddingSpan

/**
 * Card-like background used by fenced code blocks.
 *
 * The block is always laid out on its own lines and, when hidden behind an unrevealed spoiler,
 * uses the spoiler background instead of the code background.
 */
class BlockBackgroundNode<RC : BasicRenderContext> @JvmOverloads constructor(
    private val inQuote: Boolean,
    code: CodeNode<RC>,
    internal val syntaxLanguage: String? = null,
) : Node.Parent<RC>(code), Spoilerable {

    override var isRevealed: Boolean = true
    internal val copySpan = CodeCopySpan(code.content, isBlock = true)

    override fun render(builder: SpannableStringBuilder, renderContext: RC) {
        ensureEndsWithNewline(builder)
        val start = builder.length
        super.render(builder, renderContext)
        val context = renderContext.context
        val language = syntaxLanguage
        if (language != null && isRevealed && FeatureFlags.codeSyntaxHighlightingEnabled()) {
            val background = ColorUtils.compositeColors(
                ColorCompat.getThemedColor(context, R.attr.theme_chat_code),
                ColorCompat.getThemedColor(context, R.attr.colorBackgroundPrimary),
            )
            val light = ColorUtils.calculateLuminance(background) > 0.45
            val text = builder.subSequence(start, builder.length).toString()
            CodeSyntaxHighlighter.tokenize(language, text).forEach { token ->
                builder.setSpan(
                    ForegroundColorSpan(syntaxColour(token.kind, light)),
                    start + token.start, start + token.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
        ensureEndsWithNewline(builder)
        builder.setSpan(copySpan, start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        val backgroundColor = when {
            isRevealed -> ColorCompat.getThemedColor(context, R.attr.theme_chat_code)
            else -> (renderContext as? SpoilerNode.RenderContext)?.spoilerColorRes
                ?: ColorCompat.getThemedColor(context, R.attr.theme_chat_spoiler_bg)
        }

        builder.setSpan(
            BlockBackgroundSpan(
                fillColor = backgroundColor,
                borderColor = ColorCompat.getThemedColor(context, R.attr.theme_chat_codeblock_border),
                borderWidth = dpToPixels(context, BORDER_WIDTH_DP),
                cornerRadius = dpToPixels(context, CORNER_RADIUS_DP),
                leftMargin = if (inQuote) BlockQuoteNode.totalLeftMargin(context) else 0,
            ),
            start,
            builder.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        builder.setSpan(
            LeadingMarginSpan.Standard(TEXT_INSET_PX),
            start,
            builder.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        val verticalPadding = dpToPixels(context, VERTICAL_PADDING_DP)
        builder.setSpan(
            VerticalPaddingSpan(verticalPadding, verticalPadding),
            start,
            builder.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
    }

    // Two contrast-conscious palettes, chosen from the actual themed code background.
    private fun syntaxColour(kind: CodeSyntaxHighlighter.Kind, light: Boolean): Int = when (kind) {
        CodeSyntaxHighlighter.Kind.KEYWORD -> if (light) 0xff9c245d.toInt() else 0xffd6a3f3.toInt()
        CodeSyntaxHighlighter.Kind.TYPE -> if (light) 0xff155e95.toInt() else 0xff91b8ff.toInt()
        CodeSyntaxHighlighter.Kind.STRING -> if (light) 0xff28632f.toInt() else 0xffb7e58c.toInt()
        CodeSyntaxHighlighter.Kind.NUMBER -> if (light) 0xff855218.toInt() else 0xfff4c97a.toInt()
        CodeSyntaxHighlighter.Kind.COMMENT -> if (light) 0xff55616d.toInt() else 0xffa8b1be.toInt()
        CodeSyntaxHighlighter.Kind.FUNCTION -> if (light) 0xff006b7d.toInt() else 0xff9addee.toInt()
        CodeSyntaxHighlighter.Kind.PROPERTY -> if (light) 0xff6541a5.toInt() else 0xffc8b0ff.toInt()
        CodeSyntaxHighlighter.Kind.META -> if (light) 0xff92430d.toInt() else 0xffffbd90.toInt()
        CodeSyntaxHighlighter.Kind.TAG -> if (light) 0xff9c245d.toInt() else 0xfff0a5b0.toInt()
    }

    private fun ensureEndsWithNewline(builder: SpannableStringBuilder) {
        if (builder.isNotEmpty() && builder[builder.length - 1] != '\n') {
            builder.append('\n')
        }
    }

    private companion object {
        const val BORDER_WIDTH_DP = 1
        const val CORNER_RADIUS_DP = 4
        const val VERTICAL_PADDING_DP = 5

        /** Horizontal inset of the code text inside the card, in raw pixels as in the reference. */
        const val TEXT_INSET_PX = 15
    }
}
