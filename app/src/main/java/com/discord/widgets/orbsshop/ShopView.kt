package com.discord.widgets.orbsshop

import com.discord.R

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import com.google.android.material.button.MaterialButton
import com.discord.views.SearchInputView
import com.google.android.material.textfield.TextInputEditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.discord.utilities.view.recycler.BounceEdgeEffectFactory
import com.discord.stores.StoreStream
import androidx.fragment.app.FragmentManager
import rx.subscriptions.CompositeSubscription

internal class ShopView(
    context: Context,
    private val session: ShopSession,
    private val icons: ShopIcons,
    private val dialogs: FragmentManager,
) : RecyclerView(context) {
    private val ui = context
    private val style = ShopStyle(ui)
    private val wallet = ui.label("Orbs balance unavailable", 16, style.text, true).apply {
        gravity = Gravity.START
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        orbIcon(icons, style.accent, 18)
    }
    private fun overview() = ui.column().apply {
        background = ui.shape(style.panel, 20, style.line)
        pad(18, 16)
        addLine(ui.label(ui.getString(R.string.axycord_orbs_shop), 24, style.text, true).apply {
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
        addLine(ui.label("Preview cosmetics and redeem them with Orbs.", 14, style.muted), 8)
        addLine(wallet, 12)
    }
    private val refresh = icons.button(ui, R.drawable.ic_axycord_shop_refresh, "Refresh the shop", style.muted) {
        session.load(userId(), force = true)
    }
    private val status = ui.label("", 13, style.muted).apply {
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        background = ui.shape(style.panel, 14, style.line)
        pad(14, 10)
    }
    private val filters = linkedMapOf<CosmeticKind?, MaterialButton>()
    private var state = ShopState()
    private var subscription = CompositeSubscription()
    private var filter: CosmeticKind? = null
    private var query = ""
    private var visibleLimit = PAGE_SIZE
    private var detail: ShopDetail? = null

    private val header = ui.column()
    private val gallery = ShopGalleryAdapter(::renderRow)

    init {
        header.addLine(overview())
        header.addLine(searchRow(), 14)
        header.addLine(filterRail(), 10)
        header.addLine(status, 10)
        layoutManager = LinearLayoutManager(ui)
        adapter = gallery
        itemAnimator = null
        setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(32))
        clipToPadding = false
        setHasFixedSize(true)
        BounceEdgeEffectFactory.installAll(this)
        isFocusableInTouchMode = true
        descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        paintFilters()
        renderGallery()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        subscription = CompositeSubscription()
        subscription.add(session.states.subscribe(::render))
        subscription.add(StoreStream.getUsers().observeMeId().distinctUntilChanged().subscribe {
            post { if (isAttachedToWindow) session.load(it) }
        })
        session.load(userId())
    }

    override fun onDetachedFromWindow() {
        detail?.dismiss()
        subscription.unsubscribe()
        super.onDetachedFromWindow()
    }

    private fun searchRow() = ui.row().apply {
        gravity = Gravity.CENTER_VERTICAL
        val field = SearchInputView(ui).apply {
            setHint("Search cosmetics")
            (getEditText() as TextInputEditText).doAfterTextChanged {
                query = it.toString().trim()
                visibleLimit = PAGE_SIZE
                renderGallery()
            }
        }
        addView(field, LinearLayout.LayoutParams(0, ui.dp(48), 1f))
        addView(refresh, LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)).apply { marginStart = ui.dp(4) })
    }

    private fun filterRail() = HorizontalScrollView(ui).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        addView(ui.row().apply {
            val entries = listOf(
                null to "All", CosmeticKind.AVATAR to "Avatars", CosmeticKind.EFFECT to "Effects",
                CosmeticKind.FRAME to "Frames", CosmeticKind.NAMEPLATE to "Nameplates",
            )
            entries.forEachIndexed { index, (kind, label) ->
                val tab = ui.button(label, style) {
                    filter = kind
                    visibleLimit = PAGE_SIZE
                    paintFilters()
                    renderGallery()
                }.apply {
                    contentDescription = kind?.filter ?: "All cosmetics"
                    textSize = 13f
                    pad(11, 4)
                }
                filters[kind] = tab
                addView(tab, LinearLayout.LayoutParams(-2, ui.dp(48)).apply { if (index > 0) marginStart = ui.dp(6) })
            }
        })
    }

    private fun paintFilters() {
        filters.forEach { (kind, button) ->
            val selected = kind == filter
            button.isSelected = selected
            button.backgroundTintList = ColorStateList.valueOf(
                if (selected) blend(style.ink, style.accent, 0.13f) else Color.TRANSPARENT)
            button.strokeColor = ColorStateList.valueOf(if (selected) style.accent else style.line)
            button.setTextColor(if (selected) style.accent else style.text)
        }
    }

    private fun render(newState: ShopState) {
        val redraw = newState.products !== state.products || newState.owned != state.owned ||
            (newState.products == null && newState.busy != state.busy)
        if (state.userId != newState.userId) detail?.dismiss()
        state = newState
        wallet.text = state.balance?.let(::orbText) ?: "Orbs —"
        refresh.isEnabled = !state.busy
        refresh.alpha = if (state.busy) 0.50f else 1f
        val message = state.notice ?: when {
            state.products == null && state.busy -> "Loading cosmetics…"
            state.products != null && (state.balance == null || state.owned == null) ->
                "Refresh to check your balance and collection."
            state.partialCatalog -> "Some collections couldn’t load. Refresh to try again."
            else -> ""
        }
        status.text = message
        status.visibility = if (message.isBlank()) GONE else VISIBLE
        if (redraw) renderGallery()
        detail?.update(state)
    }

    private fun renderGallery(append: Boolean = false) {
        gallery.submit(shopGalleryRows(state, filter, query, visibleLimit), append)
    }

    private fun renderRow(entry: ShopGalleryRow): View = when (entry) {
        ShopGalleryRow.Header -> header
        ShopGalleryRow.Loading -> ui.row().apply {
            repeat(2) { index ->
                addView(View(ui).apply {
                    background = ui.shape(style.panel, 15, style.line)
                }, LinearLayout.LayoutParams(0, ui.dp(160), 1f).apply {
                    if (index == 1) marginStart = ui.dp(10)
                })
            }
        }
        is ShopGalleryRow.Empty -> ui.label(entry.message, 15, style.muted).apply { pad(0, 20) }
        is ShopGalleryRow.Featured -> featuredTile(entry.family)
        is ShopGalleryRow.Caption -> ui.label(entry.text, 19, style.text, true).apply {
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }
        is ShopGalleryRow.Products -> ui.row().apply {
            entry.families.forEachIndexed { index, family ->
                addView(tile(family), LinearLayout.LayoutParams(0, -1, 1f).apply {
                    if (index == 1) marginStart = ui.dp(10)
                })
            }
            if (entry.families.size == 1) {
                addView(View(ui), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = ui.dp(10) })
            }
        }
        ShopGalleryRow.More -> ui.button("Show more", style) {
            visibleLimit += PAGE_SIZE
            renderGallery(append = true)
        }
    }

    private fun featuredTile(family: ProductFamily): View {
        val offer = family.variants.first()
        return ui.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ui.pressable(style.panel, 18, style.line)
            pad(16, 14)
            val details = ui.column().apply {
                addLine(ui.label(offer.kind.singular, 12, style.muted, true))
                addLine(ui.label(family.name, 23, style.text, true), 6)
                addLine(priceLabel(family), 8)
                addLine(ui.label("Try on ›", 14, style.accent, true), 12)
            }
            addView(details, LinearLayout.LayoutParams(0, -2, 1.08f))
            addView(avatarShowcase(ui, style, StoreStream.getUsers().getMe(), offer),
                LinearLayout.LayoutParams(0, ui.dp(132), 1f))
            isFocusable = true
            setOnClickListener { open(family) }
        }
    }

    private fun tile(family: ProductFamily): View = ui.column().apply {
        val first = family.variants.first()
        background = ui.pressable(style.panel, 18, style.line)
        clipToOutline = true
        isFocusable = true
        addLine(productArt(ui, style, first), height = 118)
        val copy = ui.column().apply {
            pad(13, 12)
            addLine(ui.label(family.kind.singular, 11, style.muted, true))
            addLine(ui.label(family.name, 15, style.text, true).apply {
                minLines = 2
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, 5)
            addLine(ui.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(priceLabel(family), LinearLayout.LayoutParams(0, -2, 1f))
                val colours = family.variants.mapNotNull { it.swatch?.let { _ -> it.tint(style.accent) } }.distinct()
                colours.take(3).forEach { colour ->
                    addView(View(ui).apply {
                        background = ui.shape(colour, 6, style.line)
                        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)).apply { marginStart = ui.dp(3) })
                }
                if (family.variants.size > 1) {
                    contentDescription = "${priceText(family)}, ${family.variants.size} colours"
                    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
                }
            }, 6)
        }
        addLine(copy)
        setOnClickListener { open(family) }
    }

    private fun priceText(family: ProductFamily): String {
        val owned = state.owned
        if (owned != null && family.variants.all { it.sku in owned }) return "Owned"
        val minimum = family.variants.minOf { it.orbs }
        return if (family.variants.any { it.orbs != minimum }) "From ${orbText(minimum)}" else orbText(minimum)
    }

    private fun priceLabel(family: ProductFamily) = ui.label(priceText(family), 13, style.text, true).apply {
        if (text != "Owned") orbIcon(icons, style.accent, 14)
    }

    private fun open(family: ProductFamily) {
        detail?.dismiss()
        val next = ShopDetail(ui, family, state, session, icons, dialogs)
        detail = next
        next.show { if (detail === next) detail = null }
    }

    private fun userId() = StoreStream.getUsers().getMe().id

    private companion object {
        const val PAGE_SIZE = 24
    }
}
