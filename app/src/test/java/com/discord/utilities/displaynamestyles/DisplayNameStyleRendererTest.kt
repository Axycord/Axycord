package com.discord.utilities.displaynamestyles

import android.app.Application
import android.graphics.Typeface
import android.view.ContextThemeWrapper
import com.discord.R
import com.discord.api.user.DisplayNameStyles
import com.discord.views.DisplayNameTextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class DisplayNameStyleRendererTest {
    @Test
    fun selectedNameTypefaceWinsOverThemeAndReturnsToDefaultAfterReset() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme_Dark)
        val view = DisplayNameTextView(context).apply {
            text = "display name"
            typeface = Typeface.DEFAULT_BOLD
        }
        val base = view.typeface
        val style = DisplayNameStyles(fontId = DisplayNameStyles.FONT_CHERRY_BOMB)
        val selected = DisplayNameStyleFonts.typefaceFor(context, style.fontId)
        assertNotNull(selected)
        DisplayNameStyleRenderer.apply(view, style, DisplayNameStyleRenderer.Mode.FONT, overrideSettings = true)
        assertEquals(selected, view.typeface)
        view.typeface = Typeface.DEFAULT
        assertEquals(selected, view.typeface)
        view.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD)
        assertEquals(selected, view.typeface)
        DisplayNameStyleRenderer.apply(view, null)
        assertEquals(base, view.typeface)
    }
}
