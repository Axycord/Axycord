package com.discord.utilities.textprocessing.latex

import android.graphics.Paint
import android.text.SpannableString
import android.text.Spanned
import com.discord.utilities.textprocessing.spans.TextBackgroundSpan
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LatexFormulaTest {

    private fun message(
        formulas: List<String>
    ): android.widget.TextView {

        val lines = formulas.map { "\$$it\$" }

        val text = SpannableString(
            lines.joinToString("\n")
        )

        var start = 0

        for (line in lines) {
            text.setSpan(
                TextBackgroundSpan(0),
                start,
                start + line.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )

            start += line.length + 1
        }

        return android.widget.TextView(
            org.robolectric.RuntimeEnvironment.getApplication()
        ).apply {
            this.text = text
        }
    }

    private fun android.widget.TextView.ranges() =
        formulasIn(text as Spanned)

    private fun android.widget.TextView.rendered() =
        (text as Spanned).getSpans(
            0,
            text.length,
            EquationSpan::class.java
        ).size

    @Test
    fun processesEveryEquationBeyondFormerMessageQueueAndCacheLimits() {

        val formulas = listOf(
            "A=\\begin{bmatrix}0&3\\\\4&0\\end{bmatrix}",
            "p(\\lambda)=\\det(\\lambda I-A)",
            "(A-\\lambda I)v=0",
            "\\lambda I-A=\\begin{bmatrix}\\lambda&-3\\\\-4&\\lambda\\end{bmatrix}"
        ) + (1..64).map { "x^$it" }

        val view = message(formulas)

        val original = view.text.toString()

        assertEquals(
            formulas,
            view.ranges().map { it.formula.tex }
        )

        val queue = EquationQueue()

        queue.add(view, view.ranges(), 600)

        for (tex in formulas) {

            val key = requireNotNull(queue.next())

            assertEquals(tex, key.formula.tex)

            queue.complete(
                key,
                EquationSpan(
                    android.graphics.Picture(),
                    0
                )
            )
        }

        assertNull(queue.next())

        assertEquals(
            formulas.size,
            view.rendered()
        )

        assertEquals(
            original,
            view.text.toString()
        )

        assertEquals(
            formulas.size,
            formulasIn(
                requireNotNull(
                    restoreEquationCode(
                        view.text as Spanned
                    )
                )
            ).size
        )
    }

    @Test
    fun duplicatesRenderAtEveryPositionAndFailedTexDoesNotBlockLaterFormulas() {

        val view = message(
            List(30) { "x+y" } +
                listOf("\\badcommand", "z^2")
        )

        val queue = EquationQueue()

        queue.add(view, view.ranges(), 600)

        for (
            tex in listOf(
                "x+y",
                "\\badcommand",
                "z^2"
            )
        ) {
            val key = requireNotNull(queue.next())

            assertEquals(tex, key.formula.tex)

            queue.complete(
                key,
                if (tex == "\\badcommand") {
                    null
                } else {
                    EquationSpan(
                        android.graphics.Picture(),
                        0
                    )
                }
            )
        }

        assertNull(queue.next())

        assertEquals(31, view.rendered())

        assertEquals(
            "\\badcommand",
            view.ranges().single().formula.tex
        )
    }

    @Test
    fun recycledViewsAndCancelledWorkAreSkipped() {

        val queue = EquationQueue()

        val a = message(listOf("a", "b"))

        val b = message(listOf("c"))

        queue.add(a, a.ranges(), 600)

        queue.add(b, b.ranges(), 600)

        val key = requireNotNull(queue.next())

        a.text = "New message"

        queue.complete(
            key,
            EquationSpan(
                android.graphics.Picture(),
                0
            )
        )

        assertEquals(
            "c",
            queue.next()?.formula?.tex
        )

        assertEquals(
            "New message",
            a.text.toString()
        )

        queue.cancel(b)

        assertNull(queue.next())

        assertEquals(0, b.rendered())
    }

    @Test
    fun recognizesInlineAndDisplayDelimiters() {

        val dollar = '$'

        assertEquals(
            Formula("\\frac{1}{2}", false),
            parseFormula(
                dollar + "\\frac{1}{2}" + dollar
            )
        )

        assertEquals(
            Formula("\\int x\\,dx", true),
            parseFormula(
                "$dollar$dollar\\int x\\,dx$dollar$dollar"
            )
        )

        assertEquals(
            Formula("x^2", false),
            parseFormula("\\(x^2\\)")
        )

        assertEquals(
            Formula("\\sqrt{9}", true),
            parseFormula("\\[\\sqrt{9}\\]")
        )

        for (
            text in listOf(
                "val answer = 42",
                "\\(broken",
                "${dollar}12${dollar}",
                "\\(x\ny\\)",
                "\\(\\)"
            )
        ) {
            assertNull(text, parseFormula(text))
        }
    }

    @Test
    fun onlyReplacesTheVisibleCodeRunAndKeepsSource() {

        val prefix = "Explanation "

        val formula = "\\(x^2\\)"

        val original =
            prefix + formula + " and \\(y\\)"

        val text = SpannableString(original)

        text.setSpan(
            TextBackgroundSpan(0),
            prefix.length,
            prefix.length + formula.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )

        assertEquals(
            listOf(
                FormulaRange(
                    prefix.length,
                    prefix.length + formula.length,
                    Formula("x^2", false)
                )
            ),
            formulasIn(text)
        )

        assertEquals(
            original,
            text.toString()
        )
    }

    @Test
    fun mathBackgroundIsHiddenOnlyAfterRenderingAndReturnsOnDisable() {

        val equation = """\(x^2\)"""

        val input = "$equation\ncode"

        val text = SpannableString(input)

        val inline = TextBackgroundSpan(
            0xff000000.toInt()
        )

        val block =
            com.discord.utilities.textprocessing.spans
                .BlockBackgroundSpan(0, 0, 1, 4, 0)

        val otherCode = TextBackgroundSpan(
            0xff000000.toInt()
        )

        val copyMarker = android.text.style.StyleSpan(
            android.graphics.Typeface.BOLD
        )

        val flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

        text.setSpan(
            inline,
            0,
            equation.length,
            flags
        )

        text.setSpan(
            block,
            0,
            equation.length + 1,
            flags
        )

        text.setSpan(
            copyMarker,
            0,
            equation.length,
            flags
        )

        text.setSpan(
            otherCode,
            equation.length + 1,
            input.length,
            flags
        )

        assertNull(restoreEquationCode(text))

        val range = formulasIn(text).single()

        val drawing = EquationSpan(
            android.graphics.Picture(),
            0
        )

        val rendered = renderEquation(
            text,
            range,
            drawing
        )

        assertEquals(input, rendered.toString())

        assertEquals(-1, rendered.getSpanStart(inline))

        assertEquals(-1, rendered.getSpanStart(block))

        assertEquals(0, rendered.getSpanStart(copyMarker))

        assertEquals(
            equation.length + 1,
            rendered.getSpanStart(otherCode)
        )

        assertEquals(
            1,
            rendered.getSpans(
                0,
                rendered.length,
                EquationSpan::class.java
            ).size
        )

        assertEquals(0, text.getSpanStart(inline))

        val restored = requireNotNull(
            restoreEquationCode(rendered)
        )

        assertEquals(0, restored.getSpanStart(inline))

        assertEquals(
            equation.length + 1,
            restored.getSpanEnd(block)
        )

        assertEquals(
            equation.length + 1,
            restored.getSpanStart(otherCode)
        )

        assertEquals(
            0,
            restored.getSpans(
                0,
                restored.length,
                EquationSpan::class.java
            ).size
        )
    }

    @Test
    fun svgUsesNativeSpanAndHonorsWidthCap() {

        val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 -900 3000 1100"><path fill="#fefefe" d="M0 0 L3000 0 L3000 -900 Z"/></svg>"""

        val span = requireNotNull(
            equationPicture(svg, 20, 32)
        )

        assertEquals(
            32,
            span.getSize(
                Paint(),
                "",
                0,
                0,
                Paint.FontMetricsInt()
            )
        )

        assertNotSame(
            span,
            span.copyForRange()
        )

        assertNull(
            equationPicture(
                "<svg><use href='https://test.invalid/x'/></svg>",
                20,
                32
            )
        )
    }

    @Test fun bareDollarMathRendersWithoutTreatingCurrencyOrCodeAsMath() {
        val equation = "\$x^2\$"
        val display = "\$\$a+b\$\$"
        val ordinary = "\$12\$"
        val input = SpannableString("$equation $display $ordinary")
        assertEquals(listOf("x^2", "a+b"), formulasIn(input).map { it.formula.tex })
    }
}