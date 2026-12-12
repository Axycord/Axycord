package com.discord.widgets.channels.list

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.ViewGroup
import com.discord.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class GuildShortcutLayoutTest {
    @Test fun shortcutsDoNotAddTheirOwnDividerAroundTheOriginalChannelListSeparator() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme_Dark)
        val row = LayoutInflater.from(context)
            .inflate(R.layout.widget_channels_list_item_guild_onboarding, null) as ViewGroup
        assertEquals(1, row.childCount)
        assertEquals(R.id.guild_shortcut, row.getChildAt(0).id)
    }
}
