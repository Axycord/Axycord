package com.discord.widgets.user.badges

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.core.view.doOnLayout
import androidx.fragment.app.FragmentManager
import com.discord.R
import com.discord.app.AppBottomSheet
import com.discord.app.appViewModels
import com.discord.databinding.WidgetBadgeDetailsBinding
import com.discord.databinding.BadgeDetailTextBinding
import com.discord.utilities.images.MGImages
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.ui
import com.discord.widgets.user.Badge
import java.text.NumberFormat
import rx.subscriptions.CompositeSubscription
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** One badge's information, with its original profile description as an offline/API fallback. */
class WidgetBadgeDetails : AppBottomSheet() {
    private var binding: WidgetBadgeDetailsBinding? = null
    private var valid = false
    private val fallback: Badge by lazy { Badge(
        icon = argumentsOrDefault.getInt(ICON), text = argumentsOrDefault.getString(TITLE),
        tooltip = argumentsOrDefault.getString(DESCRIPTION), iconUrl = argumentsOrDefault.getString(IMAGE),
        badgeId = argumentsOrDefault.getString(BADGE), ownerId = argumentsOrDefault.getLong(BadgeSession.USER_ID).takeIf { it > 0 },
        obtainedAt = argumentsOrDefault.getString(DATE),
    ) }
    private val model: BadgeDetailsViewModel by appViewModels {
        BadgeDetailsViewModel(fallback.ownerId, BadgeVisibilityPolicy.directoryId(fallback.badgeId))
    }
    private val imageChanges = MGImages.DistinctChangeDetector()
    private var renderedLines: List<String>? = null

    override fun getContentViewResId() = R.layout.widget_badge_details

    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding = WidgetBadgeDetailsBinding.bind(view)
        valid = BadgeSession.current(argumentsOrDefault)
        binding?.badgeDetailCollection?.setOnClickListener {
            if (valid) fallback.ownerId?.let { owner ->
                val alreadyOpen = parentFragmentManager.fragments.any { fragment ->
                    fragment is WidgetUserBadges && fragment.isVisible && fragment.arguments?.let {
                        BadgeSession.current(it) && it.getLong(BadgeSession.USER_ID) == owner
                    } == true
                }
                if (alreadyOpen) (parentFragmentManager.findFragmentByTag(WidgetBadgeCustomization::class.java.name) as? WidgetBadgeCustomization)?.dismiss()
                else WidgetUserBadges.open(requireContext(), owner)
            }
            dismiss()
        }
        render(if (valid) BadgeDetailsViewModel.State() else BadgeDetailsViewModel.State(ended = true))
    }

    override fun bindSubscriptions(compositeSubscription: CompositeSubscription) {
        if (!valid) return
        model.observeViewState().ui(this).appSubscribe(WidgetBadgeDetails::class.java,
            subscriptionHandler = compositeSubscription::add, onNext = ::render)
    }

    private fun render(state: BadgeDetailsViewModel.State) {
        val binding = binding ?: return
        if (state.ended) {
            binding.badgeDetailName.setText(R.string.axycord_badge_session_ended)
            binding.badgeDetailIcon.isVisible = false
            binding.badgeDetailContent.removeAllViews()
            binding.badgeDetailCollection.isVisible = false
            binding.badgeDetailLoading.isVisible = false
            binding.badgeDetailNotice.isVisible = false
            return
        }
        val badge = state.badge
        val presented = badge?.asProfileBadge(requireNotNull(fallback.ownerId)) ?: fallback
        binding.badgeDetailName.text = badgeTitle(requireContext(), presented)
        bindBadgeImage(binding.badgeDetailIcon, presented, imageChanges)
        binding.badgeDetailLoading.isVisible = state.loading
        binding.badgeDetailNotice.isVisible = state.unavailable
        binding.badgeDetailNotice.setText(R.string.axycord_badge_details_unavailable)
        binding.badgeDetailCollection.isVisible = fallback.ownerId != null
        val lines = buildList {
            (badge?.description?.takeIf(String::isNotBlank) ?: fallback.tooltip?.toString())?.takeIf(String::isNotBlank)?.let(::add)
            badge?.infoLabel?.takeIf(String::isNotBlank)?.let(::add)
            badge?.stats.orEmpty().forEach { stat ->
                stat.value?.let { value ->
                    add(listOfNotNull(NumberFormat.getNumberInstance().format(value),
                        stat.unit?.takeIf(String::isNotBlank)?.replace('_', ' ')).joinToString(" "))
                }
            }
            val obtained = if (badge == null || badge.owned) badge?.obtainedAt ?: fallback.obtainedAt else null
            badgeDate(requireContext(), obtained)?.let { date -> add(getString(when (BadgeVisibilityPolicy.directoryId(fallback.badgeId)) {
                1 -> R.string.axycord_badge_nitro_since
                12 -> R.string.axycord_badge_boost_since
                else -> R.string.axycord_badge_earned_on
            }, date)) }
            badge?.displayTier?.name?.takeIf(String::isNotBlank)?.let(::add)
            badge?.displayTier?.description?.takeIf(String::isNotBlank)?.let(::add)
            badge?.progress.orEmpty().forEach { progress ->
                progress.current?.let { value ->
                    val current = NumberFormat.getNumberInstance().format(value)
                    add(if (progress.threshold != null) getString(R.string.axycord_badge_progress,
                        current, NumberFormat.getNumberInstance().format(progress.threshold))
                        else getString(R.string.axycord_badge_progress_current, current))
                }
                progress.helperText?.takeIf(String::isNotBlank)?.let(::add)
            }
            badge?.tiers.orEmpty().forEach { tier ->
                listOfNotNull(tier.name?.takeIf(String::isNotBlank), tier.milestoneText?.takeIf(String::isNotBlank),
                    badgeRarity(tier.rarity)?.let(::getString)).joinToString(" · ").takeIf(String::isNotBlank)?.let(::add)
                badgeDate(requireContext(), badge?.tierObtainedAt?.get(tier.key))?.let { date ->
                    add(getString(R.string.axycord_badge_tier_earned_on, tier.name ?: tier.milestoneText ?: tier.key, date))
                }
            }
            if (badge?.tiers.isNullOrEmpty()) badgeRarity(badge?.rarity)?.let { add(getString(it)) }
        }.distinct().ifEmpty { listOf(getString(R.string.axycord_badge_metadata_empty)) }
        if (renderedLines != lines) {
            renderedLines = lines
            binding.badgeDetailContent.removeAllViews()
            lines.forEach { line -> binding.badgeDetailContent.addView(
                BadgeDetailTextBinding.inflate(layoutInflater, binding.badgeDetailContent, false).root.apply { text = line }) }
            binding.badgeDetailContent.doOnLayout { content ->
                if (this.binding !== binding) return@doOnLayout
                val limit = (resources.displayMetrics.heightPixels * .45f).toInt()
                val height = content.height.coerceAtMost(limit)
                if (binding.badgeDetailScroll.layoutParams.height != height) {
                    binding.badgeDetailScroll.layoutParams = binding.badgeDetailScroll.layoutParams.apply { this.height = height }
                }
            }
        }
    }

    override fun onDestroyView() {
        binding = null
        renderedLines = null
        super.onDestroyView()
    }

    companion object {
        private const val ICON = "badge_icon"
        private const val TITLE = "badge_title"
        private const val DESCRIPTION = "badge_description"
        private const val IMAGE = "badge_image"
        private const val BADGE = "badge_id"
        private const val DATE = "badge_date"
        fun show(manager: FragmentManager, userId: Long?, badge: Badge) {
            WidgetBadgeDetails().apply {
                arguments = BadgeSession.arguments(userId ?: 0).apply {
                    putInt(ICON, badge.icon); putString(TITLE, badge.text?.toString())
                    putString(DESCRIPTION, badge.tooltip?.toString()); putString(IMAGE, badge.iconUrl)
                    putString(BADGE, badge.badgeId); putString(DATE, badge.obtainedAt)
                }
            }.show(manager, WidgetBadgeDetails::class.java.name)
        }
    }
}
