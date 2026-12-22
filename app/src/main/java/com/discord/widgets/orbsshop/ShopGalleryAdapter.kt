package com.discord.widgets.orbsshop

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView

internal sealed class ShopGalleryRow(val spacing: Int) {
    object Header : ShopGalleryRow(0)
    object Loading : ShopGalleryRow(12)
    data class Empty(val message: String) : ShopGalleryRow(0)
    data class Featured(val family: ProductFamily) : ShopGalleryRow(16)
    data class Caption(val text: String, val hasFeatured: Boolean) : ShopGalleryRow(if (hasFeatured) 22 else 14)
    data class Products(val families: List<ProductFamily>) : ShopGalleryRow(10)
    object More : ShopGalleryRow(14)
}

/** Data only: expanding the page does not construct views or start artwork requests. */
internal fun shopGalleryRows(
    state: ShopState, filter: CosmeticKind?, query: String, visibleLimit: Int,
): List<ShopGalleryRow> = buildList {
    add(ShopGalleryRow.Header)
    val products = state.products
    if (products == null) {
        if (state.busy) add(ShopGalleryRow.Loading)
        return@buildList
    }
    val visible = products.filter { product ->
        (filter == null || product.kind == filter) &&
            (product.name.contains(query, ignoreCase = true) ||
                product.variants.any { it.name.contains(query, ignoreCase = true) ||
                    it.colour?.contains(query, ignoreCase = true) == true })
    }
    if (visible.isEmpty()) {
        add(ShopGalleryRow.Empty(if (query.isNotEmpty()) "No cosmetics match your search."
            else "No Orbs items are available in this category."))
        return@buildList
    }
    val featured = if (query.isBlank() && filter == null && visible.size >= 3) {
        visible.take(16).firstOrNull { it.kind == CosmeticKind.AVATAR }
    } else null
    featured?.let { add(ShopGalleryRow.Featured(it)) }
    val grid = if (featured == null) visible else visible - featured
    add(ShopGalleryRow.Caption(filter?.filter ?: "All cosmetics", featured != null))
    grid.take(visibleLimit).chunked(2).forEach { add(ShopGalleryRow.Products(it)) }
    if (grid.size > visibleLimit) add(ShopGalleryRow.More)
}

/** Only viewport and prefetch rows are materialized. One holder owns the persistent search header. */
internal class ShopGalleryAdapter(
    private val render: (ShopGalleryRow) -> View,
) : RecyclerView.Adapter<ShopGalleryAdapter.Holder>() {
    private var rows: List<ShopGalleryRow> = emptyList()

    fun submit(next: List<ShopGalleryRow>, append: Boolean = false) {
        val previous = rows
        rows = next
        // The old footer is replaced by new product rows and possibly another footer.
        // Existing rows are untouched, so neither artwork nor scroll position is reset.
        val prefix = previous.size - 1
        if (append && previous.lastOrNull() == ShopGalleryRow.More &&
            next.size > prefix && next.take(prefix) == previous.take(prefix)) {
            notifyItemRemoved(prefix)
            notifyItemRangeInserted(prefix, next.size - prefix)
        } else {
            notifyDataSetChanged()
        }
    }

    override fun getItemCount() = rows.size

    override fun getItemViewType(position: Int) = if (rows[position] == ShopGalleryRow.Header) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(FrameLayout(parent.context).apply {
        layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    })

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val entry = rows[position]
        val container = holder.container
        if (entry == ShopGalleryRow.Header && container.childCount == 1) return
        container.removeAllViews()
        val view = render(entry)
        if (entry == ShopGalleryRow.Header) (view.parent as? ViewGroup)?.removeView(view)
        container.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = container.context.dp(entry.spacing)
        })
    }

    override fun onViewRecycled(holder: Holder) {
        holder.container.removeAllViews()
        super.onViewRecycled(holder)
    }

    class Holder(val container: FrameLayout) : RecyclerView.ViewHolder(container)
}
