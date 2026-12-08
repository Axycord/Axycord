package com.discord.widgets.servers

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import com.discord.R
import com.discord.databinding.*
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class ModernServerSettingsLayoutsTest {
    @Test
    fun `modern layouts satisfy shared legacy bindings in every built in theme`() {
        val layouts: List<Pair<Int, (View) -> Any>> = listOf(
            R.layout.widget_channels_list_item_actions_modern to { WidgetChannelsListItemActionsBinding.bind(it) },
            R.layout.widget_channels_list_item_thread_actions_modern to { WidgetChannelsListItemThreadActionsBinding.bind(it) },
            R.layout.widget_server_settings_ban_list_item_modern to { WidgetServerSettingsBanListItemBinding.bind(it) },
            R.layout.widget_server_settings_member_list_item_modern to { WidgetServerSettingsMemberListItemBinding.bind(it) },
            R.layout.widget_server_settings_integrations_modern to { WidgetServerSettingsIntegrationsBinding.bind(it) },
            R.layout.widget_server_settings_bans_modern to { WidgetServerSettingsBansBinding.bind(it) },
            R.layout.widget_server_settings_edit_member_modern to { WidgetServerSettingsEditMemberBinding.bind(it) },
            R.layout.widget_server_settings_moderation_modern to { WidgetServerSettingsModerationBinding.bind(it) },
            R.layout.widget_server_settings_vanity_url_modern to { WidgetServerSettingsVanityUrlBinding.bind(it) },
            R.layout.widget_server_settings_app_integration to { WidgetServerSettingsAppIntegrationBinding.bind(it) },
            R.layout.widget_server_settings_overview_modern to { WidgetServerSettingsOverviewModernBinding.bind(it) },
        )
        for (theme in listOf(R.style.AppTheme_Dark, R.style.AppTheme_Light,
            R.style.AppTheme_Dark_Darker, R.style.AppTheme_Dark_Evil, R.style.AppTheme_MaterialYou)) {
            val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), theme)
            val inflater = LayoutInflater.from(context)
            for ((resource, bind) in layouts) {
                val view = try {
                    inflater.inflate(resource, null)
                } catch (error: android.view.InflateException) {
                    throw AssertionError("Could not inflate ${context.resources.getResourceEntryName(resource)} in theme $theme", error)
                }
                assertNotNull(context.resources.getResourceEntryName(resource), bind(view))
            }
        }
    }
}
