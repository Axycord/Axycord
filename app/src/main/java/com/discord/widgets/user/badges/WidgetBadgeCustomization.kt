package com.discord.widgets.user.badges

import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.view.View
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.core.graphics.drawable.DrawableCompat
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.discord.R
import com.discord.app.AppBottomSheet
import com.discord.databinding.WidgetBadgeCustomizationBinding
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.ui
import com.discord.utilities.spans.TypefaceSpanCompat
import com.discord.widgets.notice.WidgetNoticeDialog
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import rx.subscriptions.CompositeSubscription

/** Account-backed editor. A short icon drag reorders; a stationary long press opens visibility. */
class WidgetBadgeCustomization : AppBottomSheet() {
    private var binding: WidgetBadgeCustomizationBinding? = null
    private var model: BadgeDirectoryViewModel? = null
    private var dragging = false
    private var primed = false
    private var destroying = false
    private val adapter = BadgeGridAdapter(true, { badge ->
        WidgetBadgeDetails.show(parentFragmentManager, model?.userId, badge)
    }, ::showMenu)
    private val touchHelper = ItemTouchHelper(object : ItemTouchHelper.Callback() {
        override fun isLongPressDragEnabled() = false
        override fun isItemViewSwipeEnabled() = false
        override fun getMovementFlags(list: RecyclerView, holder: RecyclerView.ViewHolder): Int {
            val item = adapter.rows.getOrNull(holder.bindingAdapterPosition)
            return if (adapter.interactionEnabled && adapter.canReorder && item?.movable == true)
                makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0) else 0
        }
        override fun onMove(list: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder) =
            adapter.move(from.bindingAdapterPosition, to.bindingAdapterPosition)
        override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit
        override fun onSelectedChanged(holder: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(holder, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) { dragging = true; updateDraggable() }
        }
        override fun clearView(list: RecyclerView, holder: RecyclerView.ViewHolder) {
            super.clearView(list, holder)
            val moved = dragging
            dragging = false
            primed = false
            if (moved && !destroying) model?.reorder(adapter.movableIds())
            updateDraggable()
        }
        override fun getAnimationDuration(list: RecyclerView, type: Int, x: Float, y: Float) = 0L
    })

    override fun getContentViewResId() = R.layout.widget_badge_customization

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        destroying = false
        val binding = WidgetBadgeCustomizationBinding.bind(view).also { this.binding = it }
        if (BadgeSession.current(argumentsOrDefault)) {
            val id = argumentsOrDefault.getLong(BadgeSession.USER_ID)
            if (id > 0) model = BadgeDirectoryViewModel.obtain(requireActivity(), id).takeIf { it.isOwn }
        }
        binding.badgeCustomizeList.layoutManager = GridLayoutManager(requireContext(), 3)
        binding.badgeCustomizeList.itemAnimator = null
        binding.badgeCustomizeList.addItemDecoration(BadgeGridAdapter.Spacing((16 * resources.displayMetrics.density).toInt()))
        binding.badgeCustomizeList.adapter = adapter
        touchHelper.attachToRecyclerView(binding.badgeCustomizeList)
        adapter.startDrag = touchHelper::startDrag
        adapter.prepareDrag = { primed = it; updateDraggable() }
        binding.badgeCustomizeRetry.setOnClickListener { model?.refresh(force = true) }
        binding.badgeCustomizeView.setOnClickListener {
            if (model?.requireViewState()?.ended != false) return@setOnClickListener
            if (!argumentsOrDefault.getBoolean(IN_COLLECTION)) WidgetUserBadges.openOwn(requireContext())
            dismiss()
        }
        render(model?.requireViewState() ?: BadgeDirectoryViewModel.State(loading = false, ended = true))
    }

    override fun onStart() {
        super.onStart()
        binding?.root?.layoutParams = binding?.root?.layoutParams?.apply {
            height = (resources.displayMetrics.heightPixels * .88f).toInt()
        }
        (dialog as? BottomSheetDialog)?.behavior?.apply { skipCollapsed = true; state = BottomSheetBehavior.STATE_EXPANDED }
        updateDraggable()
    }

    override fun bindSubscriptions(compositeSubscription: CompositeSubscription) {
        model?.let { model ->
            model.observeViewState().ui(this).appSubscribe(WidgetBadgeCustomization::class.java,
                subscriptionHandler = compositeSubscription::add, onNext = ::render)
            model.refresh()
        }
    }

    private fun render(state: BadgeDirectoryViewModel.State) {
        val binding = binding ?: return
        adapter.interactionEnabled = state.canManage && !state.saving && !state.loading && !state.ended
        adapter.canReorder = state.canReorder
        if (!dragging) adapter.submit(if (state.ended) emptyList() else state.badges.map {
            BadgeGridItem(it.asProfileBadge(requireNotNull(model).userId), it.hidden,
                protected = !BadgeVisibilityPolicy.canHide(it), movable = BadgeVisibilityPolicy.canMove(it))
        })
        binding.badgeCustomizeLoading.isVisible = state.loading && !state.loaded
        val notice = when {
            state.ended -> R.string.axycord_badge_session_ended
            state.failure == BadgeDirectoryViewModel.Failure.SAVE -> R.string.axycord_badge_save_failed
            state.failure == BadgeDirectoryViewModel.Failure.UNAVAILABLE -> R.string.axycord_badge_backend_unavailable
            state.failure != null -> R.string.axycord_badge_failed
            state.saving -> R.string.axycord_badge_saving
            state.loaded && state.badges.isEmpty() -> R.string.axycord_badge_empty
            state.loaded && !state.canReorder -> R.string.axycord_badge_reorder_nitro
            else -> null
        }
        binding.badgeCustomizeNotice.isVisible = notice != null
        notice?.let(binding.badgeCustomizeNotice::setText)
        binding.badgeCustomizeRetry.isVisible = !state.ended && state.failure == BadgeDirectoryViewModel.Failure.LOAD
        binding.badgeCustomizeView.isEnabled = !state.saving && !state.ended
        binding.badgeCustomizeView.setIsLoading(state.saving)
        isCancelable = !state.saving
        updateDraggable()
    }

    private fun updateDraggable() {
        (dialog as? BottomSheetDialog)?.behavior?.isDraggable =
            !primed && !dragging && model?.requireViewState()?.saving != true
    }

    private fun showMenu(holder: BadgeGridAdapter.Holder, item: BadgeGridItem) {
        val model = model ?: return
        if (!adapter.interactionEnabled) return
        if (item.protected) {
            WidgetNoticeDialog.show(parentFragmentManager, headerText = badgeTitle(requireContext(), item.badge),
                bodyText = getString(if (item.badge.badgeId == "1") R.string.axycord_badge_nitro_fixed else R.string.axycord_badge_staff_fixed),
                okText = getString(R.string.okay))
            return
        }
        PopupMenu(requireContext(), holder.itemView).apply {
            val label = SpannableString(getString(if (item.hidden) R.string.axycord_badge_unhide_menu else R.string.axycord_badge_hide_menu))
            label.setSpan(TypefaceSpanCompat(holder.binding.badgeName.typeface), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            menu.add(label).setIcon(if (item.hidden) R.drawable.ic_eye else R.drawable.ic_menu_visibility_off)
                .setOnMenuItemClickListener {
                    item.badge.badgeId?.toIntOrNull()?.let { id -> model.setHidden(id, !item.hidden) }
                    true
                }
            menu.getItem(0).icon?.mutate()?.let {
                DrawableCompat.setTint(it, com.discord.utilities.color.ColorCompat.getThemedColor(requireContext(), R.attr.colorInteractiveNormal))
            }
            setForceShowIcon(true)
            show()
        }
    }

    override fun onDestroyView() {
        destroying = true
        touchHelper.attachToRecyclerView(null)
        binding?.badgeCustomizeList?.adapter = null
        binding = null
        model = null
        super.onDestroyView()
    }

    companion object {
        private const val IN_COLLECTION = "badge_in_collection"
        fun show(manager: FragmentManager, userId: Long, alreadyInCollection: Boolean = false) {
            WidgetBadgeCustomization().apply {
                arguments = BadgeSession.arguments(userId).apply { putBoolean(IN_COLLECTION, alreadyInCollection) }
            }.show(manager, WidgetBadgeCustomization::class.java.name)
        }
    }
}
