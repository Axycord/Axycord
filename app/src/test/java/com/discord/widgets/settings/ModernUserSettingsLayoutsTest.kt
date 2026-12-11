package com.discord.widgets.settings

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import com.discord.R
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class ModernUserSettingsLayoutsTest {
    @Test
    fun changedSettingsInflateInEveryBuiltInTheme() {
        val screens = listOf(
            R.layout.axycord_widget_user_status_update to R.id.user_status_update_online,
            R.layout.axycord_widget_settings_account to null,
            R.layout.axycord_widget_settings_privacy to R.id.privacy_profile,
            R.layout.axycord_widget_settings_authorized_apps to null,
            R.layout.widget_settings_sessions to null,
            R.layout.widget_settings_voice to null,
            R.layout.widget_settings_notifications to null,
            R.layout.widget_settings_media to null,
            R.layout.axycord_settings_privacy_choices to R.id.axycord_privacy_choices_title,
            R.layout.axycord_settings_privacy_server_row to null,
            R.layout.axycord_settings_privacy_radio to null,
            R.layout.axycord_settings_privacy_switchview to null,
            R.layout.widget_settings_sensitive_content to R.id.settings_sensitive_explicit_header,
            R.layout.widget_settings_sensitive_content_option to R.id.sensitive_content_sheet_show,
            R.layout.widget_settings_account_edit to R.id.edit_account_username_wrap,
            R.layout.widget_settings_account_contacts_name_edit to R.id.edit_account_name_wrap,
            R.layout.widget_settings_account_email_edit to R.id.edit_account_email_wrap,
            R.layout.widget_settings_account_email_edit_confirm to R.id.edit_account_code_wrap,
            R.layout.widget_settings_account_change_password to R.id.change_password_save,
            R.layout.widget_user_phone_manage to R.id.user_phone_add_number,
            R.layout.widget_user_phone_verify to R.id.phone_digit_verification_view,
            R.layout.widget_settings_account_backup_codes to R.id.settings_backup_codes_rv,
            R.layout.widget_settings_accessibility to null,
            R.layout.widget_settings_feature_flags to null,
        )
        val themes = listOf(R.style.AppTheme_Dark, R.style.AppTheme_Light,
            R.style.AppTheme_Dark_Darker, R.style.AppTheme_Dark_Evil, R.style.AppTheme_MaterialYou)
        for (theme in themes) {
            val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), theme)
            val inflater = LayoutInflater.from(context)
            for ((layout, control) in screens) {
                val name = context.resources.getResourceEntryName(layout)
                val view = try {
                    inflater.inflate(layout, null)
                } catch (error: android.view.InflateException) {
                    throw AssertionError("Could not inflate $name in theme $theme", error)
                }
                if (control != null) assertNotNull(name, view.findViewById<View>(control))
            }
        }
    }
}
