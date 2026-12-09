package com.discord.widgets.user.badges

import android.content.Context
import android.content.Intent
import android.view.View
import androidx.core.text.BidiFormatter
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import com.discord.R
import com.discord.app.AppFragment
import com.discord.app.AppScreenRouter
import com.discord.databinding.WidgetUserBadgesBinding
import com.discord.stores.StoreStream
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.ui

/** Full-screen earned collection. A missing/restored foreign session never resolves to 'me'. */
class WidgetUserBadges : AppFragment(R.layout.widget_user_badges) {
    private var binding: WidgetUserBadgesBinding? = null
    private var model: BadgeDirectoryViewModel? = null
    private val adapter = BadgeGridAdapter(false, { badge ->
        val current = model?.requireViewState()
        val id = BadgeVisibilityPolicy.directoryId(badge.badgeId)
        val profileBadge = id?.let { current?.fallbackBadges?.firstOrNull { item -> BadgeVisibilityPolicy.directoryId(item.badgeId) == id } }
        WidgetBadgeDetails.show(parentFragmentManager, model?.userId, badge,
            catalog = current?.badges?.firstOrNull { it.badgeId == id },
            ownerName = current?.userName, subscriptionSince = profileBadge?.obtainedAt)
    })

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        val binding = WidgetUserBadgesBinding.bind(view).also { this.binding = it }
        val args = arguments
        if (args != null && BadgeSession.current(args) && args.getLong(BadgeSession.USER_ID) > 0) {
            model = BadgeDirectoryViewModel.obtain(requireActivity(), args.getLong(BadgeSession.USER_ID))
        }
        binding.badgeList.layoutManager = GridLayoutManager(requireContext(), 4)
        binding.badgeList.itemAnimator = null
        binding.badgeList.addItemDecoration(BadgeGridAdapter.Spacing((12 * resources.displayMetrics.density).toInt()))
        binding.badgeList.adapter = adapter
        binding.badgeClose.setOnClickListener { if (model?.requireViewState()?.saving != true) requireActivity().finish() }
        setOnBackPressed(handler = {
            if (model?.requireViewState()?.saving != true) requireActivity().finish()
            true
        })
        binding.badgeRetry.setOnClickListener { model?.refresh(force = true) }
        binding.badgeAction.setOnClickListener {
            val model = model ?: return@setOnClickListener
            if (model.isOwn && model.requireViewState().canManage) {
                WidgetBadgeCustomization.show(parentFragmentManager, model.userId, true)
            }
        }
        if (model == null) render(BadgeDirectoryViewModel.State(loading = false, ended = true))
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        model?.let { model ->
            model.observeViewState().ui(this).appSubscribe(WidgetUserBadges::class.java, onNext = ::render)
            model.refresh()
        }
    }

    private fun render(state: BadgeDirectoryViewModel.State) {
        val binding = binding ?: return
        val own = model?.isOwn == true
        val title = when {
            own -> getString(R.string.axycord_badge_yours)
            !state.userName.isNullOrBlank() -> getString(R.string.axycord_badge_others, BidiFormatter.getInstance().unicodeWrap(state.userName))
            else -> getString(R.string.axycord_badge_directory)
        }
        binding.badgeTitle.text = title
        binding.badgeSectionTitle.text = title
        val items = when {
            state.ended -> emptyList()
            state.loaded -> state.badges.map { it.asProfileBadge(requireNotNull(model).userId) } +
                BadgeVisibilityPolicy.profileOnlyBadges(state.fallbackBadges, state.catalogIds)
            else -> state.fallbackBadges
        }
        adapter.submit(items.map { BadgeGridItem(it) })
        binding.badgeLoading.isVisible = state.loading && items.isEmpty()
        binding.badgeEmpty.isVisible = !state.loading && state.failure == null && !state.ended && items.isEmpty()
        binding.badgeError.isVisible = state.ended || state.failure != null
        binding.badgeError.setText(when {
            state.ended -> R.string.axycord_badge_session_ended
            state.failure == BadgeDirectoryViewModel.Failure.UNAVAILABLE -> R.string.axycord_badge_backend_unavailable
            state.failure == BadgeDirectoryViewModel.Failure.SAVE -> R.string.axycord_badge_save_failed
            else -> R.string.axycord_badge_failed
        })
        binding.badgeRetry.isVisible = !state.ended && state.failure != null && state.failure != BadgeDirectoryViewModel.Failure.UNAVAILABLE
        binding.badgeAction.isVisible = own && !state.ended
        binding.badgeAction.setText(getString(R.string.axycord_badge_customize_button))
        binding.badgeAction.isEnabled = own && !state.ended && !state.saving && state.canManage
        binding.badgeAction.setIsLoading(state.saving)
        binding.badgeClose.isEnabled = !state.saving
    }

    override fun onDestroyView() {
        binding?.badgeList?.adapter = null
        binding = null
        model = null
        super.onDestroyView()
    }

    companion object {
        fun open(context: Context, userId: Long) {
            if (userId <= 0) return
            AppScreenRouter.launch(context, WidgetUserBadges::class.java, Intent().putExtras(BadgeSession.arguments(userId)))
        }
        fun openOwn(context: Context) = open(context, StoreStream.getUsers().getMe().id)
    }
}
