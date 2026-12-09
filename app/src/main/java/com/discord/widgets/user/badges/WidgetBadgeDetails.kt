package com.discord.widgets.user.badges

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.content.res.ColorStateList
import com.discord.api.user.DirectoryBadge
import com.discord.stores.StoreStream
import com.discord.utilities.color.ColorCompat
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
    private var renderedBadge: DirectoryBadge? = null
    private var renderedLoading: Boolean? = null

    override fun getContentViewResId() = R.layout.widget_badge_details

    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            maxHeight = (resources.displayMetrics.heightPixels * .87).toInt()
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding = WidgetBadgeDetailsBinding.bind(view)
        valid = BadgeSession.current(argumentsOrDefault)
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
            listOf(binding.badgeDetailIcon, binding.badgeDetailContent, binding.badgeDetailCategory,
                binding.badgeDetailSummary, binding.badgeDetailRarity, binding.badgeDetailLoading,
                binding.badgeDetailNotice).forEach { it.isVisible = false }
            return
        }
        val badge = state.badge
        val tier = badge?.displayTier
        val owner = fallback.ownerId == StoreStream.getUsers().getMe().id
        val title = badge?.name?.takeIf(String::isNotBlank) ?: badgeTitle(requireContext(), fallback)
        val rank = tier?.name?.takeIf(String::isNotBlank)
        val artwork = sequenceOf(tier?.complexIconStaticUrl, badge?.complexIconStaticUrl, badge?.imageUrl,
            fallback.iconUrl).firstOrNull { !it.isNullOrBlank() }
        binding.badgeDetailCategory.text = title
        binding.badgeDetailCategory.isVisible = rank != null && rank != title
        binding.badgeDetailName.text = rank ?: title
        bindBadgeImage(binding.badgeDetailIcon, fallback.copy(iconUrl = artwork), imageChanges)
        binding.badgeDetailLoading.isVisible = state.loading
        binding.badgeDetailNotice.isVisible = false
        val numbers = NumberFormat.getNumberInstance()
        val summary = buildList {
            badge?.infoLabel?.takeIf(String::isNotBlank)?.let(::add)
            if (owner) badge?.stats.orEmpty().forEach { stat ->
                val value = stat.value?.takeIf { it.isFinite() } ?: return@forEach
                add(listOfNotNull(numbers.format(value), stat.unit?.replace('_', ' ')).joinToString(" "))
            }
            badgeDate(requireContext(), badge?.achievedAt ?: fallback.obtainedAt)?.let { date ->
                add(getString(R.string.axycord_badge_earned_on, date))
            }
        }
        binding.badgeDetailSummary.text = summary.distinct().joinToString(" · ")
        binding.badgeDetailSummary.isVisible = summary.isNotEmpty()
        val rarity = badgeRarity(tier?.rarity ?: badge?.rarity)
        binding.badgeDetailRarity.isVisible = rarity != null
        if (rarity != null) binding.badgeDetailRarity.setText(rarity)
        if (renderedBadge == badge && renderedLoading == state.loading) return
        renderedBadge = badge
        renderedLoading = state.loading
        val content = binding.badgeDetailContent
        content.removeAllViews()
        val tiers = badge?.tiers.orEmpty()
        val currentTier = tiers.indexOfFirst { it.key == badge?.currentTier }
        val maxed = badge?.owned == true && tiers.isNotEmpty() && currentTier == tiers.lastIndex && badge.nextTier.isNullOrBlank()
        if (maxed) addLine(content, getString(R.string.axycord_badge_maxed))
        if (owner && !maxed) badge?.progress.orEmpty().forEach { progress ->
            val current = progress.current?.takeIf { it.isFinite() } ?: return@forEach
            val target = progress.threshold?.takeIf { it.isFinite() && it > 0 } ?: return@forEach
            val baseline = tiers.getOrNull(currentTier)?.requirements.orEmpty().singleOrNull()?.threshold
                ?.takeIf { it.isFinite() && it >= 0 && it < target } ?: 0.0
            addLine(content, progress.helperText?.takeIf(String::isNotBlank)
                ?: getString(R.string.axycord_badge_progress, numbers.format(current), numbers.format(target)))
            content.addView(ProgressBar(content.context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                this.progress = (((current - baseline) / (target - baseline)).coerceIn(0.0, 1.0) * max).toInt()
                progressTintList = ColorStateList.valueOf(ColorCompat.getThemedColor(context, R.attr.colorInteractiveActive))
                progressBackgroundTintList = ColorStateList.valueOf(ColorCompat.getThemedColor(context, R.attr.colorBackgroundSecondary))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)))
        }
        val description = sequenceOf(tier?.description, badge?.description, fallback.tooltip?.toString())
            .firstOrNull { !it.isNullOrBlank() }
        if (description != null) addLine(content, description)
        val columns = if (resources.configuration.fontScale >= 1.4f) 2 else 3
        tiers.withIndex().chunked(columns).forEach { group ->
            val row = LinearLayout(content.context).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                weightSum = columns.toFloat()
            }
            group.forEach { (index, level) ->
                val tile = LinearLayout(content.context).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(4), dp(14), dp(4), 0)
                }
                val locked = badge?.tierObtainedAt?.containsKey(level.key) != true &&
                    ((currentTier >= 0 && index > currentTier) || badge?.owned == false)
                val icon = sequenceOf(level.simpleIconRasterUrl, level.complexIconStaticUrl, level.simpleIconUrl)
                    .firstOrNull { !it.isNullOrBlank() }
                if (icon != null) tile.addView(com.discord.views.VitoImageView(tile.context).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    alpha = if (locked) .45f else 1f
                    bindBadgeImage(this, Badge(iconUrl = icon), MGImages.DistinctChangeDetector())
                }, LinearLayout.LayoutParams(dp(36), dp(36)))
                addLine(tile, level.name?.takeIf(String::isNotBlank) ?: level.key, centered = true)
                val milestone = level.milestoneText.orEmpty()
                if (locked || milestone.isNotBlank()) addLine(tile, if (locked)
                    getString(R.string.axycord_badge_locked_milestone, milestone).trim() else milestone, centered = true)
                row.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            content.addView(row)
        }
        if (content.childCount == 0 && !state.loading) addLine(content, getString(R.string.axycord_badge_metadata_empty))
        content.isVisible = content.childCount > 0
    }

    private fun addLine(parent: LinearLayout, label: String, centered: Boolean = false) {
        parent.addView(BadgeDetailTextBinding.inflate(layoutInflater, parent, false).root.apply {
            text = label
            if (centered) gravity = Gravity.CENTER
        })
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    override fun onDestroyView() {
        binding = null
        renderedBadge = null
        renderedLoading = null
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
