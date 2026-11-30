package com.discord.widgets.user.badges

import android.graphics.Rect
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.discord.R
import com.discord.databinding.BadgeDirectoryItemBinding
import com.discord.utilities.images.MGImages
import com.discord.widgets.user.Badge
import kotlin.math.hypot

internal data class BadgeGridItem(val badge: Badge, val hidden: Boolean = false, val protected: Boolean = false, val movable: Boolean = false) {
    val key: String get() = badge.badgeId ?: badge.iconUrl ?: badge.text.toString()
}

internal class BadgeGridAdapter(
    private val customization: Boolean,
    private val click: (Badge) -> Unit,
    private val menu: (Holder, BadgeGridItem) -> Unit = { _, _ -> },
    private val image: (com.discord.views.VitoImageView, Badge, MGImages.ChangeDetector) -> Unit = ::bindBadgeImage,
) : RecyclerView.Adapter<BadgeGridAdapter.Holder>() {
    var rows: List<BadgeGridItem> = emptyList()
        private set
    var interactionEnabled = true
    var canReorder = false
    var startDrag: (Holder) -> Unit = {}
    var prepareDrag: (Boolean) -> Unit = {}

    fun submit(items: List<BadgeGridItem>) {
        if (rows == items) return
        val previous = rows
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = previous.size
            override fun getNewListSize() = items.size
            override fun areItemsTheSame(old: Int, new: Int) = previous[old].key == items[new].key
            override fun areContentsTheSame(old: Int, new: Int) = previous[old] == items[new]
        })
        rows = items.toList()
        diff.dispatchUpdatesTo(this)
    }

    fun move(from: Int, to: Int): Boolean {
        if (!interactionEnabled || !canReorder || from !in rows.indices || to !in rows.indices ||
            !rows[from].movable || !rows[to].movable) return false
        rows = rows.toMutableList().apply { add(to, removeAt(from)) }
        notifyItemMoved(from, to)
        return true
    }

    fun movableIds() = rows.filter { it.movable }.mapNotNull { it.badge.badgeId?.toIntOrNull() }
    override fun getItemCount() = rows.size
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        BadgeDirectoryItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(rows[position])

    inner class Holder(val binding: BadgeDirectoryItemBinding) : RecyclerView.ViewHolder(binding.root) {
        private val imageChanges = MGImages.DistinctChangeDetector()
        private var downX = 0f
        private var downY = 0f
        private var pressedLong = false
        private var dragCandidate = false

        fun bind(item: BadgeGridItem) {
            val context = binding.root.context
            val title = badgeTitle(context, item.badge)
            binding.badgeName.text = title
            binding.badgeName.isVisible = customization
            binding.badgeContent.alpha = if (customization && item.hidden) .38f else 1f
            binding.root.contentDescription = if (customization && item.hidden)
                context.getString(R.string.axycord_badge_hidden_label, title) else title
            binding.badgeStateIcon.isVisible = customization && (item.hidden || item.protected)
            binding.badgeStateIcon.setImageResource(if (item.protected) R.drawable.ic_info_24dp else R.drawable.ic_menu_visibility_off)
            binding.badgeStateIcon.contentDescription = if (item.protected) context.getString(R.string.axycord_badge_fixed) else null
            binding.badgeStateIcon.setOnClickListener(if (item.protected) View.OnClickListener { if (interactionEnabled) menu(this, item) } else null)
            image(binding.badgeIcon, item.badge, imageChanges)
            binding.root.setOnClickListener { if (interactionEnabled) click(item.badge) }
            binding.root.setOnLongClickListener(if (customization) View.OnLongClickListener {
                pressedLong = true
                prepareDrag(false)
                if (interactionEnabled) menu(this, item)
                true
            } else null)
            binding.root.setOnTouchListener(if (customization) View.OnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x; downY = event.y; pressedLong = false
                        val icon = binding.badgeIcon
                        dragCandidate = interactionEnabled && canReorder && item.movable &&
                            event.x >= icon.left && event.x <= icon.right && event.y >= icon.top && event.y <= icon.bottom
                        if (dragCandidate) {
                            view.parent.requestDisallowInterceptTouchEvent(true)
                            prepareDrag(true)
                        }
                    }
                    MotionEvent.ACTION_MOVE -> if (dragCandidate && !pressedLong &&
                        hypot(event.x - downX, event.y - downY) > ViewConfiguration.get(context).scaledTouchSlop) {
                        dragCandidate = false
                        view.cancelLongPress()
                        view.isPressed = false
                        startDrag(this)
                        view.parent.requestDisallowInterceptTouchEvent(false)
                        return@OnTouchListener true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        dragCandidate = false
                        prepareDrag(false)
                        view.parent.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            } else null)
        }
    }

    class Spacing(private val gap: Int) : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(out: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
            val columns = (parent.layoutManager as? GridLayoutManager)?.spanCount ?: return
            val position = parent.getChildAdapterPosition(view).takeIf { it >= 0 } ?: return
            val column = position % columns
            val left = gap * column / columns
            val right = gap - gap * (column + 1) / columns
            val rtl = ViewCompat.getLayoutDirection(parent) == ViewCompat.LAYOUT_DIRECTION_RTL
            out.set(if (rtl) right else left, 0, if (rtl) left else right, gap)
        }
    }
}
