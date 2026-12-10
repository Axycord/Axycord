package com.discord.utilities.view.recycler

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.util.Xml
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.discord.R
import com.discord.app.DiscordViewInflater
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class ScrollBounceTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun `a scrollable page returns smoothly from both edges without changing scroll position`() {
        val page = pageWithContent(1400)
        assertTrue(page.canScrollVertically(1))
        page.dispatchNestedScroll(0, 0, 0, -96, null, ViewCompat.TYPE_TOUCH, IntArray(2))
        assertTrue(page.bounceOffset > 0f)
        assertEquals(0, page.scrollY)
        page.stopNestedScroll(ViewCompat.TYPE_TOUCH)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(0f, page.bounceOffset, 0.05f)

        page.scrollTo(0, 1000)
        assertFalse(page.canScrollVertically(1))
        page.dispatchNestedScroll(0, 0, 0, 96, null, ViewCompat.TYPE_TOUCH, IntArray(2))
        assertTrue(page.bounceOffset < 0f)
        assertEquals(1000, page.scrollY)
        page.stopNestedScroll(ViewCompat.TYPE_TOUCH)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(0f, page.bounceOffset, 0.05f)
    }

    @Test
    fun `a page that fits does not bounce`() {
        val page = pageWithContent(200)
        page.dispatchNestedScroll(0, 0, 0, -80, null, ViewCompat.TYPE_TOUCH, IntArray(2))
        assertEquals(0f, page.bounceOffset, 0f)
    }

    @Test
    fun `parent consumption is respected in both directions`() {
        with(BounceNestedScrollView) {
            assertEquals(-40, remainingEdgeDelta(-100, -60))
            assertEquals(40, remainingEdgeDelta(100, 60))
            assertEquals(0, remainingEdgeDelta(100, 130))
            assertEquals(0, remainingEdgeDelta(-100, -100))
            assertEquals(-100, remainingEdgeDelta(-100, 10))
        }
    }

    @Test
    fun `vertical lists get the spring while horizontal rails and disabled lists keep their behavior`() {
        fun list(axis: Int) = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, axis, false)
        }
        val vertical = list(RecyclerView.VERTICAL)
        val horizontal = list(RecyclerView.HORIZONTAL)
        val disabled = list(RecyclerView.VERTICAL).apply { overScrollMode = View.OVER_SCROLL_NEVER }
        BounceEdgeEffectFactory.installAll(vertical)
        BounceEdgeEffectFactory.installAll(horizontal)
        BounceEdgeEffectFactory.installAll(disabled)
        assertTrue(vertical.edgeEffectFactory is BounceEdgeEffectFactory)
        assertFalse(horizontal.edgeEffectFactory is BounceEdgeEffectFactory)
        assertFalse(disabled.edgeEffectFactory is BounceEdgeEffectFactory)
        assertEquals(View.OVER_SCROLL_NEVER, disabled.overScrollMode)
    }

    @Test
    fun guildSidebarStyleHidesNativeGlowButKeepsItsSpring() {
        val themed = android.view.ContextThemeWrapper(context, R.style.AppTheme_Dark)
        val root = android.view.LayoutInflater.from(themed).inflate(R.layout.widget_guilds_list, null)
        val guilds = root.findViewById<RecyclerView>(R.id.guild_list)
        guilds.layoutManager = LinearLayoutManager(context)
        assertEquals(View.OVER_SCROLL_NEVER, guilds.overScrollMode)
        BounceEdgeEffectFactory.installAll(root)
        assertTrue(guilds.edgeEffectFactory is BounceEdgeEffectFactory)
    }

    @Test
    fun legacySettingsScrollTypesKeepTheirBindingsAndUseTheSharedSpring() {
        val inflater = DiscordViewInflater()
        val attrs = org.robolectric.Robolectric.buildAttributeSet().build()
        val nested = inflater.createView(null, "androidx.core.widget.NestedScrollView", context,
            attrs, false, false, false, false)
        assertTrue(nested is BounceNestedScrollView)
        val framework = inflater.createView(null, "ScrollView", context, attrs,
            false, false, false, false) as BounceScrollView
        framework.addView(View(context).apply { minimumHeight = 1400 })
        framework.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
        framework.layout(0, 0, 320, 400)
        framework.dispatchNestedScroll(0, 0, 0, -96, null)
        assertTrue(framework.bounceOffset > 0f)
        assertEquals(0, framework.scrollY)
        framework.stopNestedScroll()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(0f, framework.bounceOffset, 0.05f)
    }

    @Test
    fun styledSettingsKeepTheirSpringEvenThoughTheStyleTurnsOffNativeOverscroll() {
        context.resources.getLayout(R.layout.widget_settings_feature_flags).use { xml ->
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG && xml.name == BounceNestedScrollView::class.java.name) {
                    val attrs = Xml.asAttributeSet(xml)
                    val page = BounceNestedScrollView(context, attrs).withContent(1400)
                    assertEquals(View.OVER_SCROLL_NEVER, page.overScrollMode)
                    page.dispatchNestedScroll(0, 0, 0, -96, null, ViewCompat.TYPE_TOUCH, IntArray(2))
                    assertTrue(page.bounceOffset > 0f)
                    val framework = BounceScrollView(context, attrs).withContent(1400)
                    framework.dispatchNestedScroll(0, 0, 0, -96, null)
                    assertTrue(framework.bounceOffset > 0f)
                    return
                }
            }
        }
        error("Feature Flags has no bounce scroll container")
    }

    @Test
    fun explicitXmlOverscrollOptOutStillDisablesBothSprings() {
        context.resources.getLayout(R.layout.widget_channel_settings_archive_modern).use { xml ->
            while (xml.next() != XmlPullParser.START_TAG) check(xml.eventType != XmlPullParser.END_DOCUMENT)
            val attrs = Xml.asAttributeSet(xml)
            val page = BounceNestedScrollView(context, attrs).withContent(1400)
            page.dispatchNestedScroll(0, 0, 0, -96, null, ViewCompat.TYPE_TOUCH, IntArray(2))
            assertEquals(0f, page.bounceOffset, 0f)
            val framework = BounceScrollView(context, attrs).withContent(1400)
            framework.dispatchNestedScroll(0, 0, 0, -96, null)
            assertEquals(0f, framework.bounceOffset, 0f)
        }
    }

    private fun pageWithContent(contentHeight: Int) = BounceNestedScrollView(context).withContent(contentHeight)

    private fun <T : ViewGroup> T.withContent(contentHeight: Int): T = apply {
        addView(View(context).apply { minimumHeight = contentHeight }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, contentHeight))
        measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
        layout(0, 0, 320, 400)
    }
}
