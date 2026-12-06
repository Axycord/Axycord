package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.discord.R
import com.discord.api.guild.GuildFeature
import com.discord.api.guild.onboarding.GuildOnboardingSettings
import com.discord.api.guild.onboarding.OnboardingQuestion
import com.discord.api.permission.Permission
import com.discord.app.AppFragment
import com.discord.app.appViewModels
import com.discord.databinding.ServerManagementReorderItemBinding
import com.discord.databinding.WidgetServerSettingsOnboardingBinding
import com.discord.models.domain.NonceGenerator
import com.discord.stores.StoreStream
import com.discord.utilities.guilds.GuildManagementEligibility
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.widgets.notice.WidgetNoticeDialog
import com.discord.widgets.servers.community.WidgetServerSettingsEnableCommunitySteps
import com.discord.widgets.settings.SettingsNavigation
import rx.Subscription

class WidgetServerSettingsOnboarding : AppFragment(R.layout.widget_server_settings_onboarding) {
    private val guildId get() = arguments?.getLong(ARG_GUILD) ?: mostRecentIntent.getLongExtra(ARG_GUILD, 0L)
    private val viewModel: ServerSettingsOverviewViewModel by appViewModels { ServerSettingsOverviewViewModel(guildId) }
    private var bound: WidgetServerSettingsOnboardingBinding? = null
    private var original: GuildOnboardingSettings? = null
    private var draft: GuildOnboardingSettings? = null
    private var busy = false
    private var attempted = false
    private var accountId = 0L
    private var request: Subscription? = null
    private var discardConfirmed = false
    private val expanded = mutableSetOf<Long>()

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        retainInstance = true
        val b = WidgetServerSettingsOnboardingBinding.bind(view).also { bound = it }
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        setActionBarTitle(R.string.server_onboarding_page)
        setActionBarDisplayHomeAsUpEnabled()
        setOnBackPressed(handler = {
            when {
                busy -> true
                draft == original || discardConfirmed -> false
                else -> {
                    WidgetNoticeDialog.show(parentFragmentManager, headerText = getString(R.string.server_onboarding_page),
                        bodyText = getString(R.string.server_automod_discard), okText = getString(R.string.server_management_remove),
                        cancelText = getString(R.string.cancel), listenerMap = mapOf(R.id.notice_ok to {
                            discardConfirmed = true; appActivity?.onBackPressed()
                        }))
                    true
                }
            }
        })
        b.onboardingGuide.setOnClickListener { WidgetServerSettingsGuide.launch(it.context, guildId) }
        b.onboardingReload.setOnClickListener { load() }
        b.onboardingEnableCommunity.setOnClickListener { WidgetServerSettingsEnableCommunitySteps.launch(it.context, guildId) }
        b.onboardingEnabled.setContainerClickListener { edit { it.copy(enabled = !it.enabled) } }
        b.onboardingDefault.setContainerClickListener { edit { it.copy(mode = 0) } }
        b.onboardingAdvanced.setContainerClickListener { edit { it.copy(mode = 1) } }
        b.onboardingChannels.setOnClickListener {
            if (canEdit() && !busy) ServerManagementChannelPicker.show(parentFragmentManager, CHANNELS, guildId, draft?.defaultChannelIds.orEmpty())
        }
        b.onboardingAddQuestion.setOnClickListener {
            if (canEdit() && !busy) ServerOnboardingQuestionSheet.show(parentFragmentManager, QUESTION, guildId,
                OnboardingQuestion(NonceGenerator.computeNonce(), ""), false)
        }
        b.onboardingPreview.setOnClickListener {
            draft?.let { ServerOnboardingPreviewSheet.show(parentFragmentManager, it) }
        }
        b.onboardingSave.setText(getString(R.string.save_changes))
        b.onboardingSave.setOnClickListener { save() }
        b.onboardingReset.setOnClickListener { draft = original; render() }
        parentFragmentManager.setFragmentResultListener(CHANNELS, viewLifecycleOwner) { _, result ->
            edit { it.copy(defaultChannelIds = result.getLongArray(ServerManagementSelectionSheet.RESULT_IDS)?.toList().orEmpty()) }
        }
        parentFragmentManager.setFragmentResultListener(QUESTION, viewLifecycleOwner) { _, result ->
            if (!canEdit() || busy) return@setFragmentResultListener
            val question = OnboardingSettingsJson.gson.fromJson(result.getString("draft"), OnboardingQuestion::class.java)
            edit { settings ->
                val index = settings.prompts.indexOfFirst { it.id == question.id }
                val prompts = settings.prompts.filterNot { it.id == question.id }.toMutableList()
                if (!result.getBoolean("remove")) {
                    if (index < 0) prompts.add(question) else prompts.add(index.coerceAtMost(prompts.size), question)
                }
                settings.copy(prompts = prompts)
            }
        }
        render()
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        viewModel.observeViewState().ui(this).appSubscribe(javaClass) { model ->
            when (model) {
                is ServerSettingsOverviewViewModel.ViewState.Unauthorized -> appActivity?.onBackPressed()
                is ServerSettingsOverviewViewModel.ViewState.Loaded -> {
                    if (StoreStream.getUsers().getMe().id != accountId) { draft = null; original = null; appActivity?.onBackPressed(); return@appSubscribe }
                    setActionBarSubtitle(model.guild.name)
                    if (!model.guild.hasFeature(GuildFeature.COMMUNITY)) {
                        bound?.onboardingStatus?.setText(R.string.server_onboarding_community_required)
                        bound?.onboardingEnableCommunity?.isVisible = true
                        bound?.onboardingForm?.isVisible = false
                        bound?.onboardingReload?.isVisible = false
                    } else {
                        bound?.onboardingEnableCommunity?.isVisible = false
                        if (!attempted && (original == null || draft == original)) load() else render()
                    }
                }
                else -> Unit
            }
        }
    }
    private fun canEdit(): Boolean {
        val me = StoreStream.getUsers().getMe()
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        return me.id == accountId && guild.hasFeature(GuildFeature.COMMUNITY) && PermissionUtils.canAndIsElevated(
            Permission.MANAGE_GUILD or Permission.MANAGE_ROLES, StoreStream.getPermissions().getGuildPermissions()[guildId], me.mfaEnabled, guild.mfaLevel)
    }
    private fun edit(transform: (GuildOnboardingSettings) -> GuildOnboardingSettings) {
        if (!canEdit() || busy) return
        draft = draft?.let(transform); render()
    }
    private fun load() {
        if (busy) return
        busy = true; attempted = true; render()
        RestAPI.api.getGuildOnboardingSettings(guildId).restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass,
            context = context, subscriptionHandler = { request = it },
            errorHandler = { bound?.onboardingStatus?.setText(R.string.server_onboarding_unavailable) },
            onTerminated = { busy = false; request = null; controls() }, onNext = { settings ->
                if (StoreStream.getUsers().getMe().id == accountId) {
                    original = settings.copy(guildId = guildId, prompts = settings.prompts.orEmpty(), defaultChannelIds = settings.defaultChannelIds.orEmpty())
                    draft = original; render()
                }
            })
    }
    private fun validation(settings: GuildOnboardingSettings): String? {
        if (settings.mode !in 0..1) return getString(R.string.server_onboarding_unknown)
        if (!settings.enabled && original?.let { it.prompts == settings.prompts && it.defaultChannelIds == settings.defaultChannelIds && it.mode == settings.mode } == true) return null
        settings.prompts.filter { it.type in 0..1 }.forEach { question ->
            runCatching { question.validate() }.exceptionOrNull()?.message?.let { return it }
        }
        val channels = StoreStream.getChannels().getChannelsForGuild(guildId)
        val roleIds = GuildManagementEligibility.assignableRoles(guildId).map { it.id }.toSet()
        if (settings.prompts.filter { it.type in 0..1 }.flatMap { it.options }.any { answer ->
            answer.channelIds.any { id -> channels[id]?.let { GuildManagementEligibility.publicChannel(guildId, it) } != true } ||
                answer.roleIds.any { it !in roleIds }
        }) return getString(R.string.server_onboarding_invalid_assignment)
        if (settings.enabled && !GuildManagementEligibility.coverage(settings).eligible) return getString(R.string.server_onboarding_invalid_coverage)
        return null
    }
    private fun save() {
        val settings = draft ?: return
        val previous = original ?: return
        if (busy || !canEdit() || settings == previous) return
        validation(settings)?.let { bound?.onboardingValidation?.text = it; return }
        busy = true; controls()
        RestAPI.api.updateGuildOnboardingSettings(guildId, settings.updateFrom(previous)).restSubscribeOn(retry = false).ui(this)
            .appSubscribe(javaClass, context = context, subscriptionHandler = { request = it },
                onTerminated = { busy = false; request = null; controls() }, onNext = {
                    if (StoreStream.getUsers().getMe().id == accountId) {
                        original = it.copy(guildId = guildId); draft = original; render()
                    }
                })
    }
    private fun render() {
        val b = bound ?: return
        val settings = draft
        b.onboardingForm.isVisible = settings != null
        if (settings != null) {
            b.onboardingStatus.text = if (settings.prompts.any { it.type !in 0..1 }) getString(R.string.server_onboarding_unknown)
                else getString(if (settings.enabled) R.string.server_automod_on else R.string.server_automod_off)
            b.onboardingEnabled.setChecked(settings.enabled, false)
            b.onboardingDefault.setChecked(settings.mode == 0, false)
            b.onboardingAdvanced.setChecked(settings.mode == 1, false)
            b.onboardingChannels.text = getString(R.string.server_onboarding_default_channels, settings.defaultChannelIds.size)
            val coverage = GuildManagementEligibility.coverage(settings)
            b.onboardingCoverage.text = getString(R.string.server_onboarding_coverage, coverage.total, coverage.chattable, coverage.unavailable)
            b.onboardingPrejoinList.removeAllViews(); b.onboardingPostjoinList.removeAllViews()
            settings.prompts.forEachIndexed { index, question ->
                val parent = if (question.inOnboarding) b.onboardingPrejoinList else b.onboardingPostjoinList
                questionRow(parent, settings, index, question)
            }
        }
        controls()
    }
    private fun questionRow(parent: LinearLayout, settings: GuildOnboardingSettings, index: Int, question: OnboardingQuestion) {
        val row = ServerManagementReorderItemBinding.inflate(layoutInflater, parent, false)
        row.reorderTitle.text = question.title
        row.reorderDescription.text = getString(R.string.server_onboarding_answers, question.options.size) +
            if (question.id in expanded) "\n" + question.options.joinToString("\n") { it.title } else ""
        row.reorderDescription.setOnClickListener {
            if (!expanded.add(question.id)) expanded.remove(question.id); render()
        }
        row.root.setOnClickListener {
            if (canEdit() && !busy && question.type in 0..1) ServerOnboardingQuestionSheet.show(parentFragmentManager, QUESTION, guildId, question, true)
        }
        row.reorderTitle.setOnClickListener { row.root.performClick() }
        row.reorderUp.isEnabled = index > 0
        row.reorderDown.isEnabled = index < settings.prompts.lastIndex
        row.reorderUp.setOnClickListener { moveQuestion(index, index - 1) }
        row.reorderDown.setOnClickListener { moveQuestion(index, index + 1) }
        row.reorderRemove.isEnabled = question.type in 0..1
        row.reorderRemove.setOnClickListener { edit { it.copy(prompts = it.prompts.filterNot { value -> value.id == question.id }) } }
        row.root.tag = question.id
        parent.addView(row.root)
    }
    private fun moveQuestion(from: Int, to: Int) = edit { settings ->
        val prompts = settings.prompts.toMutableList()
        if (from in prompts.indices && to in prompts.indices) prompts.add(to, prompts.removeAt(from))
        settings.copy(prompts = prompts)
    }
    private fun controls() {
        val b = bound ?: return
        val settings = draft
        val enabled = !busy && canEdit() && (settings?.mode ?: -1) in 0..1
        fun View.enableTree(value: Boolean) {
            isEnabled = value
            if (this is ViewGroup) for (index in 0 until childCount) getChildAt(index).enableTree(value)
        }
        b.onboardingForm.enableTree(enabled)
        listOf(b.onboardingPrejoinList, b.onboardingPostjoinList).forEach { list ->
            for (childIndex in 0 until list.childCount) {
                val row = ServerManagementReorderItemBinding.bind(list.getChildAt(childIndex))
                val questionIndex = settings?.prompts?.indexOfFirst { it.id == row.root.tag } ?: -1
                row.reorderUp.isEnabled = enabled && questionIndex > 0
                row.reorderDown.isEnabled = enabled && questionIndex >= 0 && questionIndex < settings!!.prompts.lastIndex
                row.reorderRemove.isEnabled = enabled && (settings?.prompts?.getOrNull(questionIndex)?.type ?: -1) in 0..1
            }
        }
        b.onboardingPreview.isEnabled = !busy && settings != null
        b.onboardingReload.isVisible = !busy && original == null
        b.onboardingSave.setIsLoading(busy)
        val error = settings?.let(::validation)
        b.onboardingValidation.text = if (!canEdit() && settings != null) getString(R.string.server_onboarding_permission_required) else error.orEmpty()
        b.onboardingSave.isEnabled = enabled && settings != original && error == null
        b.onboardingReset.isEnabled = !busy && settings != original
    }
    override fun onPause() { request?.unsubscribe(); request = null; busy = false; attempted = draft != original; super.onPause() }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        private const val ARG_GUILD = "GUILD_ID"
        private const val CHANNELS = "onboarding_default_channels"
        private const val QUESTION = "onboarding_question"
        fun launch(context: Context, guildId: Long) = SettingsNavigation.launch(context, WidgetServerSettingsOnboarding::class.java,
            Intent().putExtra(ARG_GUILD, guildId))
    }
}
