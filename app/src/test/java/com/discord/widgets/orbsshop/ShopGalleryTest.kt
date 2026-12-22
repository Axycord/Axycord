package com.discord.widgets.orbsshop

import android.app.Activity
import android.app.Application
import android.view.View
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.gson.JsonObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ShopGalleryTest {
    private val ui: Application get() = RuntimeEnvironment.getApplication()

    @Test fun showMoreAppendsRowsWithoutRebindingExistingProducts() {
        val state = ShopState(products = (1L..55L).map { family(it, CosmeticKind.EFFECT) })
        val adapter = ShopGalleryAdapter { View(ui) }
        val initial = shopGalleryRows(state, CosmeticKind.EFFECT, "", 24)
        adapter.submit(initial)
        val events = mutableListOf<String>()
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onChanged() { events += "changed" }
            override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) { events += "remove:$positionStart:$itemCount" }
            override fun onItemRangeInserted(positionStart: Int, itemCount: Int) { events += "insert:$positionStart:$itemCount" }
        })
        val more = shopGalleryRows(state, CosmeticKind.EFFECT, "", 48)
        adapter.submit(more, append = true)
        assertEquals(initial.dropLast(1), more.take(initial.size - 1))
        assertEquals(listOf("remove:14:1", "insert:14:13"), events)
        events.clear()
        val all = shopGalleryRows(state, CosmeticKind.EFFECT, "", 72)
        adapter.submit(all, append = true)
        assertEquals(listOf("remove:26:1", "insert:26:4"), events)
        assertEquals(state.products, all.filterIsInstance<ShopGalleryRow.Products>().flatMap { it.families })
        assertEquals(1, (all.last() as ShopGalleryRow.Products).families.size)
    }

    @Test fun filtersSearchAndFeaturedItemRetainTheirCatalogRules() {
        val avatar = family(1L, CosmeticKind.AVATAR)
        val frame = family(2L, CosmeticKind.FRAME)
        val effect = family(3L, CosmeticKind.EFFECT)
        val state = ShopState(products = listOf(avatar, frame, effect))
        val all = shopGalleryRows(state, null, "", 24)
        assertEquals(ShopGalleryRow.Featured(avatar), all[1])
        assertEquals(listOf(frame, effect), all.filterIsInstance<ShopGalleryRow.Products>().flatMap { it.families })
        assertEquals(listOf(frame), shopGalleryRows(state, CosmeticKind.FRAME, "", 24)
            .filterIsInstance<ShopGalleryRow.Products>().flatMap { it.families })
        assertEquals(listOf(effect), shopGalleryRows(state, null, "item 3", 24)
            .filterIsInstance<ShopGalleryRow.Products>().flatMap { it.families })
        assertTrue(shopGalleryRows(state, null, "absent", 24).last() is ShopGalleryRow.Empty)
        assertEquals(listOf(ShopGalleryRow.Header, ShopGalleryRow.Loading),
            shopGalleryRows(ShopState(busy = true), null, "", 24))
    }

    @Test fun expandedCatalogOnlyBindsViewportRows() {
        val state = ShopState(products = (1L..240L).map { family(it, CosmeticKind.FRAME) })
        var rendered = 0
        val adapter = ShopGalleryAdapter {
            rendered++
            View(ui).apply { minimumHeight = 200 }
        }
        val list = RecyclerView(ui).apply {
            layoutManager = LinearLayoutManager(ui).apply { isItemPrefetchEnabled = false }
            itemAnimator = null
            this.adapter = adapter
        }
        adapter.submit(shopGalleryRows(state, CosmeticKind.FRAME, "", 24))
        layout(list)
        // Expand while the old footer is visible, as in the real Show More flow.
        list.scrollToPosition(adapter.itemCount - 1)
        layout(list)
        val manager = list.layoutManager as LinearLayoutManager
        val oldAnchor = manager.findFirstVisibleItemPosition()
        assertTrue(oldAnchor > 0)
        adapter.submit(shopGalleryRows(state, CosmeticKind.FRAME, "", 240), append = true)
        layout(list)
        assertEquals(oldAnchor, manager.findFirstVisibleItemPosition())
        assertEquals(122, adapter.itemCount)
        assertTrue("Only the viewport should bind: $rendered", rendered < 20)
        list.scrollToPosition(100)
        layout(list)
        assertTrue((list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition() > 90)
        assertTrue("Expanded list retained too many rows", list.childCount < 10)
        assertTrue(rendered < 30)
    }

    @Test fun catalogArtworkLoadsAtMeasuredSizeAndReleasesOnDetach() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        activity.setContentView(root)
        val requests = mutableListOf<Pair<Int, Int>>()
        var clears = 0
        val image = object : CatalogThumbnail(activity, "https://cdn.discordapp.com/effect.png") {
            override fun loadThumbnail(url: String, width: Int, height: Int) { requests += width to height }
            override fun clearThumbnail() { clears++ }
        }
        image.layout(0, 0, 120, 80)
        assertTrue(requests.isEmpty())
        root.addView(image, FrameLayout.LayoutParams(120, 80))
        image.layout(0, 0, 120, 80)
        assertEquals(listOf(120 to 80), requests)
        root.removeView(image)
        assertEquals(1, clears)
        root.addView(image, FrameLayout.LayoutParams(120, 80))
        image.layout(0, 0, 120, 80)
        assertEquals(listOf(120 to 80, 120 to 80), requests)
        root.removeView(image)
        assertEquals(2, clears)
    }

    private fun layout(view: View) {
        view.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 480, 600)
    }

    private fun family(id: Long, kind: CosmeticKind) = ProductFamily("Item $id",
        listOf(Offer(id, "Item $id", "", kind, 100, null, null, JsonObject())))
}
