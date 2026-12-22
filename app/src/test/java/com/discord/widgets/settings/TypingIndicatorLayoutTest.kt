package com.discord.widgets.settings

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import com.discord.R
import com.discord.databinding.WidgetSettingsTypingIndicatorBinding
import com.discord.databinding.WidgetTypingIndicatorInfoBinding
import com.discord.databinding.WidgetTypingIndicatorChoicesBinding
import com.discord.api.user.TypingIndicatorStyle
import com.discord.api.user.TypingIndicatorEmoji
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class TypingIndicatorLayoutTest {
    @Test fun newScreensInflateInHostThemesAndCustomEmojiRowFallsBack() {
        assertTrue(WidgetSettings.routes[R.id.settings_typing_indicator]?.invoke() is WidgetSettingsTypingIndicator)
        for (theme in listOf(R.style.AppTheme_Dark, R.style.AppTheme_Light,
            R.style.AppTheme_Dark_Darker, R.style.AppTheme_Dark_Evil, R.style.AppTheme_MaterialYou)) {
            val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), theme)
            val inflater = LayoutInflater.from(context)
            val editor = WidgetSettingsTypingIndicatorBinding.inflate(inflater)
            assertFalse(editor.typingPreviewEmoji.bind(TypingIndicatorStyle.DEFAULT))
            val style = TypingIndicatorStyle(List(3) { TypingIndicatorEmoji(unicodeEmoji = "⭐") }, 1, 1)
            assertTrue(editor.typingPreviewEmoji.bind(style))
            assertFalse(editor.typingPreviewEmoji.bind(null))
            assertNotNull(editor.typingApply)
            assertNotNull(editor.typingSlots)
            assertNotNull(WidgetTypingIndicatorChoicesBinding.inflate(inflater).typingChoiceRows)
            assertNotNull(WidgetTypingIndicatorInfoBinding.inflate(inflater).typingInfoCheck)
        }
    }
}
