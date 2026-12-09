package com.discord.widgets.user.badges

import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.core.text.BidiFormatter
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
import com.discord.utilities.user.UserUtils.isPremium
import com.discord.widgets.user.Badge
import java.text.NumberFormat
import rx.subscriptions.CompositeSubscription
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** One badge's information, with its original profile description as an offline/API fallback. */
class WidgetBadgeDetails : AppBottomSheet() {
    private var binding: WidgetBadgeDetailsBinding? = null
    private var valid = false
    private var catalogBadge: DirectoryBadge? = null
    private val fallback: Badge by lazy { Badge(
        icon = argumentsOrDefault.getInt(ICON), text = argumentsOrDefault.getString(TITLE),
        tooltip = argumentsOrDefault.getString(DESCRIPTION), iconUrl = argumentsOrDefault.getString(IMAGE),
        badgeId = argumentsOrDefault.getString(BADGE), ownerId = argumentsOrDefault.getLong(BadgeSession.USER_ID).takeIf { it > 0 },
        obtainedAt = argumentsOrDefault.getString(DATE),
    ) }
    private val model: BadgeDetailsViewModel by appViewModels {
        BadgeDetailsViewModel(fallback.ownerId, BadgeVisibilityPolicy.directoryId(fallback.badgeId), catalogBadge = catalogBadge)
    }
    private var artwork: BadgeArtwork? = null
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
        binding = WidgetBadgeDetailsBinding.bind(view).also { artwork = BadgeArtwork(it.badgeDetailIcon) }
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
        if (state.ended || state.withheld) {
            artwork?.dispose()
            artwork = null
            binding.badgeDetailName.setText(if (state.ended) R.string.axycord_badge_session_ended else R.string.axycord_badge_metadata_empty)
            listOf(binding.badgeDetailIcon, binding.badgeDetailContent, binding.badgeDetailCategory,
                binding.badgeDetailSummary, binding.badgeDetailRarity, binding.badgeDetailLoading).forEach { it.isVisible = false }
            return
        }
        val badge = state.badge
        val tier = badge?.displayTier
        val owner = fallback.ownerId == StoreStream.getUsers().getMe().id
        val badgeId = badge?.badgeId ?: BadgeVisibilityPolicy.directoryId(fallback.badgeId)
        val title = badge?.name?.takeIf(String::isNotBlank) ?: badgeTitle(requireContext(), fallback)
        val rank = tier?.name?.takeIf(String::isNotBlank)
        binding.badgeDetailCategory.text = title
        binding.badgeDetailCategory.isVisible = badgeId != 1 && rank != null && rank != title
        binding.badgeDetailName.text = if (badgeId == 1 && rank != null)
            getString(R.string.axycord_badge_nitro_tier, rank) else rank ?: title
        artwork?.bind(badgeArtworkUrls(badge, fallback.iconUrl, badge?.badgeId ?: BadgeVisibilityPolicy.directoryId(fallback.badgeId)), fallback.icon)
        binding.badgeDetailLoading.isVisible = state.loading
        val numbers = NumberFormat.getNumberInstance()
        val summary = buildList {
            badge?.infoLabel?.takeIf(String::isNotBlank)?.let(::add)
            badge?.stats.orEmpty().forEach { stat ->
                val value = stat.value?.takeIf { it.isFinite() } ?: return@forEach
                add(listOfNotNull(numbers.format(value), stat.unit?.replace('_', ' ')).joinToString(" "))
            }
            val accountSince = argumentsOrDefault.getString(SINCE)
            if (badgeId == 1 && badge?.infoLabel.isNullOrBlank()) {
                badgeDate(requireContext(), accountSince)?.let { add(getString(R.string.axycord_badge_subscriber_since, it)) }
            }
            val earnedAt = badge?.achievedAt ?: fallback.obtainedAt?.takeUnless { it == accountSince }
            badgeDate(requireContext(), earnedAt)?.let { add(getString(R.string.axycord_badge_earned_on, it)) }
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
        if (maxed && owner) addLine(content, getString(R.string.axycord_badge_maxed))
        val nextThreshold = tiers.firstOrNull { it.key == badge?.nextTier }?.requirements.orEmpty().singleOrNull()?.threshold
        val targetProgress = if (!maxed) badge?.progress.orEmpty().mapNotNull { progress ->
            val current = progress.current?.takeIf { it.isFinite() } ?: return@mapNotNull null
            val target = (progress.threshold ?: nextThreshold)?.takeIf { it.isFinite() && it > 0 } ?: return@mapNotNull null
            Triple(progress, current, target)
        } else emptyList()
        if (targetProgress.isNotEmpty()) {
            val name = argumentsOrDefault.getString(OWNER_NAME)?.takeIf(String::isNotBlank)
            addLine(content, when {
                owner -> getString(R.string.axycord_badge_your_progress)
                name != null -> getString(R.string.axycord_badge_person_progress, BidiFormatter.getInstance().unicodeWrap(name))
                else -> getString(R.string.axycord_badge_generic_progress)
            })
        }
        targetProgress.forEach { (progress, current, target) ->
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
        val realViewerNitro = StoreStream.getUsers().getMeWithoutDeveloperOverrides().isPremium
        val description = when {
            shouldExplainNitroSubscription(badgeId, owner, realViewerNitro) -> getString(R.string.axycord_badge_subscribe_explainer)
            badgeId == 1 && !owner -> null
            else -> sequenceOf(tier?.description, badge?.description, fallback.tooltip?.toString()).firstOrNull { !it.isNullOrBlank() }
        }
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
        artwork?.dispose()
        artwork = null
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
        private const val OWNER_NAME = "badge_owner_name"
        private const val SINCE = "badge_since"

        fun show(manager: FragmentManager, userId: Long?, badge: Badge, catalog: DirectoryBadge? = null,
            ownerName: String? = null, subscriptionSince: String? = null) {
            val target = userId ?: badge.ownerId
            if (target != null && badge.ownerId != null && target != badge.ownerId) return
            WidgetBadgeDetails().apply {
                catalogBadge = catalog
                arguments = BadgeSession.arguments(target ?: 0).apply {
                    putString(OWNER_NAME, ownerName)
                    val profileNitroSince = badge.obtainedAt.takeIf { catalog == null && BadgeVisibilityPolicy.directoryId(badge.badgeId) == 1 }
                    putString(SINCE, subscriptionSince ?: profileNitroSince)
                    putInt(ICON, badge.icon); putString(TITLE, badge.text?.toString())
                    putString(DESCRIPTION, badge.tooltip?.toString()); putString(IMAGE, badge.iconUrl)
                    putString(BADGE, badge.badgeId); putString(DATE, badge.obtainedAt)
                }
            }.show(manager, WidgetBadgeDetails::class.java.name)
        }
    }
}
