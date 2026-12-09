package com.discord.widgets.settings.guildboost

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import com.discord.R
import com.discord.app.AppFragment
import com.discord.app.AppScreenRouter
import com.discord.app.AppViewFlipper
import com.discord.stores.StoreStream
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.ui
import com.discord.widgets.guilds.WidgetGuildSelector
import com.discord.widgets.servers.guildboost.WidgetGuildBoost
import com.discord.widgets.servers.guildboost.WidgetGuildBoostConfirmation
import com.discord.widgets.servers.guildboost.WidgetGuildBoostTransfer

class WidgetSettingsGuildBoost : AppFragment(R.layout.axycord_widget_settings_boost) {
    private val preferredGuildId: Long?
        get() = mostRecentIntent.getLongExtra(INTENT_EXTRA_BOOST_TARGET, -1L)
            .takeIf { it > 0L && StoreStream.getGuilds().getGuild(it) != null }

    private lateinit var viewModel: SettingsGuildBoostViewModel
    private lateinit var flipper: AppViewFlipper
    private lateinit var subscriptions: WidgetSettingsGuildBoostSubscriptionAdapter
    private lateinit var samples: SettingsGuildBoostSampleGuildAdapter
    private lateinit var summary: TextView
    private lateinit var noSlots: View
    private lateinit var suggestedServers: View

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        setActionBarTitle(R.string.axycord_server_boosts)
        val preferredGuild = preferredGuildId?.let { StoreStream.getGuilds().getGuild(it) }
        if (preferredGuild != null) setActionBarSubtitle(getString(R.string.axycord_boosts_target, preferredGuild.name))
        else setActionBarSubtitle(R.string.user_settings)
        viewModel = ViewModelProvider(this)[SettingsGuildBoostViewModel::class.java]
        flipper = view.findViewById(R.id.settings_boost_flipper)
        summary = view.findViewById(R.id.settings_boost_summary)
        noSlots = view.findViewById(R.id.settings_boost_empty)
        suggestedServers = view.findViewById(R.id.settings_boost_suggested_servers)
        subscriptions = WidgetSettingsGuildBoostSubscriptionAdapter(view.findViewById(R.id.settings_boost_recycler))
        samples = SettingsGuildBoostSampleGuildAdapter()
        view.findViewById<RecyclerView>(R.id.settings_boost_recycler).adapter = subscriptions
        view.findViewById<RecyclerView>(R.id.settings_boost_sample_guilds).adapter = samples
        view.findViewById<View>(R.id.settings_boost_retry).setOnClickListener { viewModel.retryClicked() }
        WidgetGuildSelector.registerForResult(this) { guildId, _ -> viewModel.handleGuildSearchCallback(guildId) }
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        viewModel.observeViewState().ui(this).appSubscribe(javaClass, onNext = ::render)
    }

    private fun render(state: SettingsGuildBoostViewModel.ViewState) {
        when (state) {
            SettingsGuildBoostViewModel.ViewState.Loading -> flipper.displayedChild = VIEW_LOADING
            SettingsGuildBoostViewModel.ViewState.Failure -> flipper.displayedChild = VIEW_FAILURE
            is SettingsGuildBoostViewModel.ViewState.Loaded -> {
                flipper.displayedChild = VIEW_LOADED
                summary.text = getString(R.string.axycord_boosts_summary, state.availableCount, state.appliedCount)
                noSlots.visibility = if (state.guildBoostItems.isEmpty()) View.VISIBLE else View.GONE
                suggestedServers.visibility = if (state.sampleGuildItems.isEmpty()) View.GONE else View.VISIBLE
                subscriptions.configure(
                    state.guildBoostItems,
                    { slotId ->
                        val target = preferredGuildId
                        viewModel.subscribeClicked(slotId, target)
                        if (target == null) WidgetGuildSelector.launch(this)
                    },
                    { slot, guildId ->
                        val target = preferredGuildId?.takeUnless { it == guildId }
                        viewModel.transferClicked(slot, guildId, target)
                        if (target == null) WidgetGuildSelector.launch(this, filterFunction = WidgetGuildSelector.GuildFilterFunction(StoreStream.getGuilds().getGuilds().keys - guildId))
                    },
                    viewModel::cancelClicked,
                    state.canCancelBoosts,
                    state.canUncancelBoosts,
                )
                samples.configure(state.sampleGuildItems) { guildId ->
                    WidgetGuildBoost.create(requireContext(), guildId)
                }
                handlePendingAction(state.pendingAction)
            }
        }
    }

    private fun handlePendingAction(action: SettingsGuildBoostViewModel.PendingAction?) {
        when (action) {
            is SettingsGuildBoostViewModel.PendingAction.Subscribe -> {
                val guildId = action.targetGuildId ?: return
                WidgetGuildBoostConfirmation.create(requireContext(), guildId, action.slotId)
            }
            is SettingsGuildBoostViewModel.PendingAction.Transfer -> {
                val guildId = action.targetGuildId ?: return
                WidgetGuildBoostTransfer.create(requireContext(), action.previousGuildId, guildId, action.slot)
            }
            is SettingsGuildBoostViewModel.PendingAction.Cancel ->
                GuildBoostCancelDialog.show(parentFragmentManager, action.slotId)
            is SettingsGuildBoostViewModel.PendingAction.Uncancel ->
                GuildBoostUncancelDialog.show(parentFragmentManager, action.slotId)
            null -> return
        }
        viewModel.consumePendingAction()
    }

    companion object {
        private const val VIEW_LOADING = 0
        private const val VIEW_FAILURE = 1
        private const val VIEW_LOADED = 2
        private const val INTENT_EXTRA_BOOST_TARGET = "BOOST_TARGET_GUILD_ID"

        fun launch(context: Context, preferredGuildId: Long? = null) = AppScreenRouter.launch(
            context,
            WidgetSettingsGuildBoost::class.java,
            preferredGuildId?.let { Intent().putExtra(INTENT_EXTRA_BOOST_TARGET, it) },
        )
    }
}
