package com.discord.widgets.settings.account

import android.app.Application
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.discord.R
import com.discord.widgets.user.WidgetUserSetCustomStatus
import com.google.android.material.textfield.TextInputLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "en-w320dp")
class AccountInputLayoutTest {
    private val context by lazy {
        val app = RuntimeEnvironment.getApplication()
        val config = Configuration(app.resources.configuration).apply { fontScale = 1.5f }
        ContextThemeWrapper(app.createConfigurationContext(config), R.style.AppTheme_Dark)
    }

    private fun measure(view: View) {
        val density = context.resources.displayMetrics.density
        val width = View.MeasureSpec.makeMeasureSpec((320 * density).toInt(), View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec((600 * density).toInt(), View.MeasureSpec.EXACTLY)
        view.measure(width, height)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    @Test fun accountFieldsHaveOneOutlinedSurface() {
        val controls = mapOf(
            R.layout.widget_settings_account_edit to R.id.edit_account_username_wrap,
            R.layout.widget_settings_account_contacts_name_edit to R.id.edit_account_name_wrap,
            R.layout.widget_settings_account_email_edit to R.id.edit_account_email_wrap,
            R.layout.widget_settings_account_email_edit_confirm to R.id.edit_account_code_wrap,
            R.layout.widget_settings_account_change_password to R.id.change_password_current_password_input,
        )
        controls.forEach { (layout, control) ->
            val view = LayoutInflater.from(context).inflate(layout, null)
            measure(view)
            val field = view.findViewById<TextInputLayout>(control)
            assertEquals(TextInputLayout.BOX_BACKGROUND_OUTLINE, field.boxBackgroundMode)
            assertTrue(field.width > 0)
            assertEquals(null, (field.parent as ViewGroup).background)
        }
    }

    @Test fun phoneCodeAndNumberFitAtCompactWidthWithLargerText() {
        val view = LayoutInflater.from(context).inflate(R.layout.widget_user_phone_manage, null)
        val phone = view.findViewById<LinearLayout>(R.id.user_phone_add_number)
        val country = phone.findViewById<TextInputLayout>(R.id.phone_or_email_country_code_wrap)
        val number = phone.findViewById<TextInputLayout>(R.id.phone_or_email_main_input_wrap)
        country.editText!!.setText("+1242")
        measure(view)
        assertEquals(LinearLayout.VERTICAL, phone.orientation)
        assertEquals(context.getText(R.string.country_code), country.hint)
        assertEquals(phone.width, country.width)
        assertEquals(phone.width, number.width)
        assertTrue(country.editText!!.paint.measureText(country.hint.toString()) < country.editText!!.width)
        assertEquals("+1242", country.editText!!.text.toString())
        assertEquals(0, country.editText!!.layout.getEllipsisCount(0))
    }

    @Test fun changePasswordDoesNotShowAnOrphanMfaLabel() {
        val view = LayoutInflater.from(context).inflate(R.layout.widget_settings_account_change_password, null)
        measure(view)
        assertFalse(view.walk().filterIsInstance<TextView>().any { it.text == context.getText(R.string.two_fa) })
        assertEquals(TextInputLayout.BOX_BACKGROUND_OUTLINE,
            view.findViewById<TextInputLayout>(R.id.change_password_new_password_input).boxBackgroundMode)
    }

    @Test fun customStatusLabelsResolveBothSingularAndPluralDurations() {
        assertEquals("Clear in 30 minutes", WidgetUserSetCustomStatus.durationLabel(context, minutes = 30).toString())
        assertEquals("Clear in 1 hour", WidgetUserSetCustomStatus.durationLabel(context, hours = 1).toString())
        assertEquals("Clear in 4 hours", WidgetUserSetCustomStatus.durationLabel(context, hours = 4).toString())
    }

    private fun View.walk(): Sequence<View> = sequence {
        yield(this@walk)
        if (this@walk is ViewGroup) {
            for (i in 0 until childCount) yieldAll(getChildAt(i).walk())
        }
    }
}
