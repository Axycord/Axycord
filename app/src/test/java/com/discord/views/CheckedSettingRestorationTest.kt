package com.discord.views

import android.app.Application
import android.os.Parcelable
import android.util.SparseArray
import android.view.ContextThemeWrapper
import android.view.View
import com.discord.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class CheckedSettingRestorationTest {
    @Test
    fun `restoring an older page does not overwrite a setting changed in another submenu`() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme_Dark)
        for (oldValue in listOf(false, true)) {
            val rowId = View.generateViewId()
            val previous = CheckedSetting(context, null).apply { id = rowId; isChecked = oldValue }
            val saved = SparseArray<Parcelable>()
            previous.saveHierarchyState(saved)

            var persisted = !oldValue
            var writes = 0
            val restored = CheckedSetting(context, null).apply {
                id = rowId
                isChecked = persisted
                setOnCheckedListener { persisted = it; writes++ }
            }
            restored.restoreHierarchyState(saved)

            assertEquals(oldValue, restored.isChecked)
            assertEquals(!oldValue, persisted)
            assertEquals(0, writes)
            restored.findViewById<View>(R.id.setting_container).performClick()
            assertEquals(!oldValue, persisted)
            assertEquals(1, writes)
        }
    }
}
