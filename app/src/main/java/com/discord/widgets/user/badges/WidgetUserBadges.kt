package com.discord.widgets.user.badges

import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.discord.R
import com.discord.api.user.DirectoryBadge
import com.discord.app.AppFragment
import com.discord.app.AppScreenRouter
import com.discord.app.AppToast
import com.discord.app.appViewModels
import com.discord.databinding.BadgeDirectoryItemBinding
import com.discord.databinding.WidgetUserBadgesBinding
import com.discord.utilities.images.MGImages
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.ui
import com.discord.utilities.uri.UriHandler
import com.discord.views.VitoImageView
import java.text.NumberFormat

class WidgetUserBadges : AppFragment(R.layout.widget_user_badges) {
    private val model: BadgeDirectoryViewModel by appViewModels {
        BadgeDirectoryViewModel(mostRecentIntent.getLongExtra(USER_ID, 0),
            mostRecentIntent.takeIf { it.hasExtra(BADGE_ID) }?.getIntExtra(BADGE_ID, 0))
    }
    private var binding: WidgetUserBadgesBinding? = null
    private var resumedBefore = false
    private val adapter = BadgeAdapter { open(requireContext(), model.userId, it.badgeId) }

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        val binding = WidgetUserBadgesBinding.bind(view).also { this.binding = it }
        setActionBarTitle(R.string.axycord_badge_directory)
        setActionBarDisplayHomeAsUpEnabled()
        binding.badgeList.layoutManager = LinearLayoutManager(requireContext())
        binding.badgeList.adapter = adapter
        binding.badgeRetry.setOnClickListener { model.refresh() }
        binding.badgeVisibility.setOnClickListener { model.requireViewState().detail?.let { model.setHidden(!it.hidden) } }
        binding.badgeGuide.setOnClickListener { UriHandler.handle(requireContext(), BADGE_GUIDE) }
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        val binding = binding ?: return
        model.observeViewState().ui(this).appSubscribe(WidgetUserBadges::class.java) { state ->
            binding.badgeLoading.isVisible = state.loading
            val empty = !state.loading && !state.ended && !state.error && state.badges.isEmpty()
            binding.badgeErrorBox.isVisible = state.ended || state.error || empty
            binding.badgeError.setText(when {
                state.ended -> R.string.axycord_badge_session_ended
                empty -> R.string.axycord_badge_empty
                else -> R.string.axycord_badge_failed
            })
            binding.badgeRetry.isVisible = !state.ended
            val content = !state.loading && !state.ended && !state.error
            binding.badgeList.isVisible = content && model.badgeId == null
            binding.badgeDetailScroll.isVisible = content && state.detail != null
            adapter.badges = state.badges
            adapter.notifyDataSetChanged()
            state.detail?.let { badge ->
                setActionBarTitle(badge.name)
                image(binding.badgeDetailIcon, badge.imageUrl)
                binding.badgeDetailName.text = badge.name
                binding.badgeDetailStatus.setText(status(badge))
                binding.badgeDetailTiers.removeAllViews()
                val lines = buildList {
                    badge.infoLabel?.takeIf(String::isNotBlank)?.let(::add)
                    badge.progress.orEmpty().forEach { progress ->
                        progress.threshold?.let { threshold -> add(getString(R.string.axycord_badge_progress,
                            NumberFormat.getNumberInstance().format(progress.current), NumberFormat.getNumberInstance().format(threshold))) }
                    }
                    badge.tiers.orEmpty().forEach { tier ->
                        val label = listOfNotNull(tier.milestoneText?.takeIf(String::isNotBlank), rarity(tier.rarity)?.let(::getString)).joinToString(" · ")
                        if (label.isNotBlank()) add(label)
                    }
                    if (badge.tiers.isNullOrEmpty()) rarity(badge.rarity)?.let { add(getString(it)) }
                }
                lines.distinct().forEach { line -> binding.badgeDetailTiers.addView(TextView(requireContext(), null, 0, R.style.UiKit_TextView).apply {
                    text = line
                    val spacing = (12 * resources.displayMetrics.density).toInt()
                    setPadding(0, spacing, 0, 0)
                }) }
                binding.badgeVisibility.isVisible = state.canManage && BadgeVisibilityPolicy.canHide(badge)
                binding.badgeVisibility.setText(getString(if (badge.hidden) R.string.axycord_badge_show else R.string.axycord_badge_hide))
                binding.badgeVisibility.setIsLoading(state.saving)
                binding.badgeFixed.isVisible = state.canManage && badge.owned && !BadgeVisibilityPolicy.canHide(badge)
            }
        }
        model.observeSaved().ui(this).appSubscribe(WidgetUserBadges::class.java) { AppToast.show(this, R.string.axycord_badge_updated) }
    }

    override fun onResume() {
        super.onResume()
        if (resumedBefore && !model.requireViewState().loading && !model.requireViewState().saving) model.refresh()
        resumedBefore = true
    }

    override fun onDestroyView() {
        binding?.badgeList?.adapter = null
        binding = null
        super.onDestroyView()
    }

    private class BadgeAdapter(private val click: (DirectoryBadge) -> Unit) : RecyclerView.Adapter<BadgeHolder>() {
        var badges: List<DirectoryBadge> = emptyList()
        override fun getItemCount() = badges.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = BadgeHolder(
            BadgeDirectoryItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        override fun onBindViewHolder(holder: BadgeHolder, position: Int) = holder.bind(badges[position], click)
    }

    private class BadgeHolder(private val binding: BadgeDirectoryItemBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(badge: DirectoryBadge, click: (DirectoryBadge) -> Unit) {
            binding.badgeName.text = badge.name
            binding.badgeStatus.setText(status(badge))
            image(binding.badgeIcon, badge.imageUrl)
            binding.root.setOnClickListener { click(badge) }
        }
    }

    companion object {
        private const val USER_ID = "badge_user_id"
        private const val BADGE_ID = "directory_badge_id"
        private const val BADGE_GUIDE = "https://support.discord.com/hc/en-us/articles/44369363856663-Discord-Profile-Badges-What-Each-Badge-Means"
        fun open(context: Context, userId: Long, badgeId: Int? = null) = AppScreenRouter.launch(context, WidgetUserBadges::class.java,
            Intent().putExtra(USER_ID, userId).apply { badgeId?.let { putExtra(BADGE_ID, it) } })
        private fun status(badge: DirectoryBadge) = when {
            !badge.owned -> R.string.axycord_badge_not_earned
            badge.hidden -> R.string.axycord_badge_hidden
            else -> R.string.axycord_badge_enabled
        }
        private fun rarity(value: Int?) = when (value) {
            1 -> R.string.axycord_badge_common
            2 -> R.string.axycord_badge_rare
            3 -> R.string.axycord_badge_epic
            5 -> R.string.axycord_badge_mythic
            else -> null
        }
        private fun image(view: VitoImageView, url: String?) {
            view.visibility = if (url == null) View.INVISIBLE else View.VISIBLE
            if (url == null) view.setImageURI(null as String?) else MGImages.setImage(view, url, useSmallCache = true)
        }
    }
}
