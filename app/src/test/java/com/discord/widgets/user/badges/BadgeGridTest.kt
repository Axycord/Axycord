package com.discord.widgets.user.badges

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.discord.R
import com.discord.databinding.WidgetUserBadgesBinding
import com.discord.widgets.user.Badge
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class BadgeGridTest {
    private fun context(style: Int = R.style.AppTheme_Dark): Context =
        ContextThemeWrapper(RuntimeEnvironment.getApplication(), style)

    @Test fun `four column collection measures square tiles on narrow and wide screens for each built in theme`() {
        for (style in listOf(R.style.AppTheme_Dark, R.style.AppTheme_Light,
            R.style.AppTheme_Dark_Darker, R.style.AppTheme_Dark_Evil, R.style.AppTheme_MaterialYou)) {
            for (width in listOf(320, 400, 800)) {
                val context = context(style)
                val binding = WidgetUserBadgesBinding.inflate(LayoutInflater.from(context))
                val adapter = adapter(false)
                binding.badgeList.layoutManager = GridLayoutManager(context, 4)
                binding.badgeList.adapter = adapter
                adapter.submit((1..12).map { BadgeGridItem(badge(it)) })
                measure(binding.root, width, 900)
                val list = binding.badgeList
                assertEquals(4, (list.layoutManager as GridLayoutManager).spanCount)
                val tile = list.findViewHolderForAdapterPosition(0) as BadgeGridAdapter.Holder
                assertEquals(tile.itemView.width, tile.itemView.height)
                assertEquals(View.GONE, tile.binding.badgeName.visibility)
                assertTrue(tile.binding.badgeIcon.width > 0)
                assertNotNull(tile.binding.badgeName.typeface)
            }
        }
    }

    @Test fun `customization uses three columns dims hidden badges and shows protected information`() {
        val context = context()
        val list = RecyclerView(context).apply { layoutManager = GridLayoutManager(context, 3) }
        val adapter = adapter(true)
        list.adapter = adapter
        adapter.submit(listOf(BadgeGridItem(badge(1), protected = true, movable = true),
            BadgeGridItem(badge(18), hidden = true), BadgeGridItem(badge(21), movable = true)))
        measure(list, 400, 500)
        val nitro = list.findViewHolderForAdapterPosition(0) as BadgeGridAdapter.Holder
        val hidden = list.findViewHolderForAdapterPosition(1) as BadgeGridAdapter.Holder
        assertEquals(1f, nitro.binding.badgeContent.alpha, 0f)
        assertEquals(.38f, hidden.binding.badgeContent.alpha, 0f)
        assertEquals(View.VISIBLE, nitro.binding.badgeStateIcon.visibility)
        assertEquals(View.VISIBLE, hidden.binding.badgeStateIcon.visibility)
        assertEquals(View.VISIBLE, hidden.binding.badgeName.visibility)
        assertTrue(hidden.itemView.contentDescription.contains("hidden"))
        // GridLayoutManager distributes a remainder pixel across columns and equalizes row heights.
        assertTrue(kotlin.math.abs(nitro.itemView.width - nitro.itemView.height) <= 1)
    }

    @Test fun `tap opens details and stationary long press opens visibility instead of dragging`() {
        var clicked = 0; var menus = 0; var drags = 0
        val adapter = BadgeGridAdapter(true, { clicked++ }, { _, _ -> menus++ }, { _, _, _ -> })
        val holder = adapter.onCreateViewHolder(FrameLayout(context()), 0)
        adapter.submit(listOf(BadgeGridItem(badge(18), movable = true)))
        adapter.canReorder = true; adapter.startDrag = { drags++ }
        adapter.onBindViewHolder(holder, 0)
        holder.itemView.performClick()
        holder.itemView.performLongClick()
        assertEquals(1, clicked); assertEquals(1, menus); assertEquals(0, drags)
        adapter.interactionEnabled = false
        holder.itemView.performClick(); holder.itemView.performLongClick()
        assertEquals(1, clicked); assertEquals(1, menus)
    }

    @Test fun `short icon movement begins drag and preserves hidden and fixed positions`() {
        var drags = 0
        val adapter = adapter(true)
        val holder = adapter.onCreateViewHolder(FrameLayout(context()), 0)
        adapter.submit(listOf(BadgeGridItem(badge(1), movable = true), BadgeGridItem(badge(18), movable = true),
            BadgeGridItem(badge(22), protected = true), BadgeGridItem(badge(99), hidden = true)))
        adapter.canReorder = true; adapter.startDrag = { drags++ }
        adapter.onBindViewHolder(holder, 0)
        val parent = FrameLayout(context()).apply { addView(holder.itemView) }
        measure(parent, 150, 150)
        val icon = holder.binding.badgeIcon
        val x = (icon.left + icon.right) / 2f; val y = (icon.top + icon.bottom) / 2f
        holder.itemView.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0))
        holder.itemView.dispatchTouchEvent(MotionEvent.obtain(0, 20, MotionEvent.ACTION_MOVE, x + 40, y, 0))
        assertEquals(1, drags)
        assertTrue(adapter.move(0, 1))
        assertEquals(listOf(18, 1), adapter.movableIds())
        assertFalse(adapter.move(1, 2)); assertFalse(adapter.move(1, 3))
    }

    private fun adapter(customization: Boolean) = BadgeGridAdapter(customization, {}, image = { _, _, _ -> })
    private fun badge(id: Int) = Badge(text = "Badge $id", badgeId = id.toString(), ownerId = 1)
    private fun measure(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
        shadowOf(Looper.getMainLooper()).idle()
    }
}
