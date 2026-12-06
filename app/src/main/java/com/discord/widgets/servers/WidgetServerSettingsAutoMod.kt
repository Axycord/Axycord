package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.discord.R
import com.discord.api.channel.Channel
import com.discord.api.channel.getDisplayName
import com.discord.api.guild.automod.AutoModAction
import com.discord.api.guild.automod.AutoModActionMetadata
import com.discord.api.guild.automod.AutoModRule
import com.discord.api.permission.Permission
import com.discord.app.AppFragment
import com.discord.app.appViewModels
import com.discord.databinding.ServerAutomodRuleItemBinding
import com.discord.databinding.WidgetServerSettingsAutomodBinding
import com.discord.stores.StoreStream
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.views.CheckedSetting
import com.discord.widgets.notice.WidgetNoticeDialog
import com.discord.widgets.settings.SettingsNavigation
import com.google.android.material.textfield.TextInputLayout
import rx.Observable
import rx.Subscription

/** Guild/account-scoped native rule editor. Writes never retry automatically. */
class WidgetServerSettingsAutoMod : AppFragment(R.layout.widget_server_settings_automod) {
    private val guildId get() = arguments?.getLong(ARG_GUILD) ?: mostRecentIntent.getLongExtra(ARG_GUILD, 0L)
    private val viewModel: ServerSettingsOverviewViewModel by appViewModels { ServerSettingsOverviewViewModel(guildId) }
    private var bound: WidgetServerSettingsAutomodBinding? = null
    private var rules: List<AutoModRule>? = null
    private var original: AutoModRule? = null
    private var draft: AutoModRule? = null
    private var accountId = 0L
    private var busy = false
    private var attempted = false
    private var rendering = false
    private var request: Subscription? = null

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        retainInstance = true
        val binding = WidgetServerSettingsAutomodBinding.bind(view).also { bound = it }
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        setActionBarTitle(R.string.server_automod)
        setActionBarDisplayHomeAsUpEnabled()
        setOnBackPressed(handler = {
            when {
                busy -> true
                draft == null -> false
                original == draft -> { closeEditor(); true }
                else -> { confirm(R.string.server_automod, R.string.server_automod_discard, ::closeEditor); true }
            }
        })
        binding.automodReload.setOnClickListener { load() }
        binding.automodCreate.setOnClickListener { chooseTrigger() }
        binding.automodSave.setText(getString(R.string.save_changes))
        binding.automodSave.setOnClickListener { save() }
        binding.automodReset.setOnClickListener {
            if (original == null) closeEditor() else { draft = original; renderEditor() }
        }
        binding.automodDelete.setOnClickListener {
            val rule = original ?: return@setOnClickListener
            confirm(R.string.server_automod_delete, R.string.server_automod_delete_confirm) {
                perform { RestAPI.api.deleteGuildAutoModRule(guildId, rule.id).map { rules.orEmpty().filterNot { it.id == rule.id } } }
            }
        }
        listOf(binding.automodName, binding.automodKeywords, binding.automodRegex, binding.automodAllowlist,
            binding.automodMentionLimit, binding.automodBlockMessage, binding.automodTimeoutSeconds).forEach { field ->
            field.editText?.doAfterTextChanged { if (!rendering && !busy) readInputs() }
        }
        listOf(binding.automodEnabled, binding.automodProfanity, binding.automodSexual, binding.automodSlurs,
            binding.automodRaid, binding.automodBlock, binding.automodAlert, binding.automodTimeout,
            binding.automodMemberBlock).forEach { setting ->
            setting.setOnCheckedListener { if (!rendering && !busy) readInputs() }
        }
        binding.automodRoles.setOnClickListener {
            select(ROLES, getString(R.string.server_automod_exemptions),
                StoreStream.getGuilds().getRoles()[guildId].orEmpty().values.sortedByDescending { it.position }
                    .filter { it.id != guildId }.map { it.id to it.name }, draft?.exemptRoles.orEmpty(), 20)
        }
        binding.automodChannels.setOnClickListener {
            select(CHANNELS, getString(R.string.channel_select), channels().map { it.id to it.getDisplayName() }, draft?.exemptChannels.orEmpty(), 50)
        }
        binding.automodAlertChannel.setOnClickListener {
            select(ALERT, getString(R.string.channel_select), channels().filter { it.type in listOf(Channel.GUILD_TEXT, Channel.GUILD_ANNOUNCEMENT) }
                .map { it.id to it.getDisplayName() }, draft?.actions?.firstOrNull { it.type == 2 }?.metadata?.channelId?.let(::listOf).orEmpty())
        }
        listOf(TRIGGER, ROLES, CHANNELS, ALERT).forEach { key ->
            parentFragmentManager.setFragmentResultListener(key, viewLifecycleOwner) { _, result ->
                if (busy || !canManage()) return@setFragmentResultListener
                val ids = result.getLongArray(ServerManagementSelectionSheet.RESULT_IDS)?.toList().orEmpty()
                val rule = draft
                when (key) {
                    TRIGGER -> ids.firstOrNull()?.toInt()?.let { trigger ->
                        if (rules.orEmpty().count { it.triggerType == trigger } >= AutoModRule.TRIGGER_LIMITS.getValue(trigger)) {
                            Toast.makeText(requireContext(), R.string.server_automod_limit, Toast.LENGTH_SHORT).show()
                        } else {
                            original = null
                            draft = AutoModRule.create(guildId, trigger, triggerName(trigger))
                        }
                    }
                    ROLES -> if (rule != null) draft = rule.copy(exemptRoles = ids)
                    CHANNELS -> if (rule != null) draft = rule.copy(exemptChannels = ids)
                    ALERT -> if (rule != null) draft = rule.copy(actions = rule.actions.map {
                        if (it.type == 2) it.copy(metadata = it.details.copy(channelId = ids.firstOrNull())) else it
                    })
                }
                render()
            }
        }
        render()
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        StoreStream.getUsers().observeMe().ui(this).appSubscribe(javaClass) {
            if (it.id != accountId) { request?.unsubscribe(); draft = null; rules = null; appActivity?.onBackPressed() }
        }
        viewModel.observeViewState().ui(this).appSubscribe(javaClass) { model ->
            when (model) {
                is ServerSettingsOverviewViewModel.ViewState.Unauthorized -> appActivity?.onBackPressed()
                is ServerSettingsOverviewViewModel.ViewState.Loaded -> {
                    setActionBarSubtitle(model.guild.name)
                    if (!attempted && draft == null) load()
                    controls()
                }
                else -> Unit
            }
        }
    }

    private fun canManage(permission: Long = Permission.MANAGE_GUILD): Boolean {
        if (StoreStream.getUsers().getMe().id != accountId) return false
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        return PermissionUtils.canAndIsElevated(permission, StoreStream.getPermissions().getGuildPermissions()[guildId],
            StoreStream.getUsers().getMe().mfaEnabled, guild.mfaLevel)
    }

    private fun channels() = StoreStream.getChannels().getChannelsForGuild(guildId).values.sortedWith(compareBy({ it.position }, { it.id }))
    private fun select(key: String, title: String, options: List<Pair<Long, String>>, selected: List<Long>, limit: Int = 1) {
        if (!busy && canManage()) ServerManagementSelectionSheet.show(parentFragmentManager, key, title, options, selected, limit)
    }
    private fun chooseTrigger() = select(TRIGGER, getString(R.string.server_automod_create),
        AutoModRule.TRIGGER_LIMITS.filter { (trigger, max) -> rules.orEmpty().count { it.triggerType == trigger } < max }
            .keys.map { it.toLong() to triggerName(it) }, emptyList())

    private fun load() = perform(close = false) { RestAPI.api.getGuildAutoModRules(guildId) }

    private fun save() {
        val rule = draft ?: return
        if (runCatching { rule.validate() }.isFailure || rule == original || !rule.supported) return
        if (rule.actions != original?.actions && rule.actions.any { it.type == 3 } && !canManage(Permission.MODERATE_MEMBERS)) {
            bound?.automodValidation?.setText(R.string.server_automod_no_timeout_permission)
            return
        }
        if (original == null && rules.orEmpty().count { it.triggerType == rule.triggerType } >= AutoModRule.TRIGGER_LIMITS.getValue(rule.triggerType)) return
        perform {
            val update = rule.updateFrom(original)
            val operation = if (original == null) RestAPI.api.createGuildAutoModRule(guildId, update)
                else RestAPI.api.updateGuildAutoModRule(guildId, rule.id, update)
            operation.map { saved -> rules.orEmpty().filterNot { it.id == saved.id } + saved }
        }
    }

    private fun perform(close: Boolean = true, operation: () -> Observable<List<AutoModRule>>) {
        if (busy || !canManage()) return
        busy = true
        attempted = true
        controls()
        operation().restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, context = context,
            subscriptionHandler = { request = it },
            errorHandler = { if (rules == null) bound?.automodStatus?.setText(R.string.server_automod_failed) },
            onTerminated = { busy = false; request = null; controls() },
            onNext = { result ->
                if (StoreStream.getUsers().getMe().id == accountId) {
                    rules = result
                    if (close) { original = null; draft = null }
                    render()
                }
            })
    }

    private fun closeEditor() { original = null; draft = null; render() }

    private fun render() {
        val binding = bound ?: return
        val editing = draft != null
        binding.automodList.isVisible = !editing
        binding.automodCreate.isVisible = !editing && rules != null
        binding.automodEditor.isVisible = editing
        if (!editing) {
            binding.automodList.removeAllViews()
            rules?.forEach { rule ->
                val row = ServerAutomodRuleItemBinding.inflate(layoutInflater, binding.automodList, false)
                row.automodRuleName.text = rule.name
                row.automodRuleDescription.text = getString(R.string.server_automod_rule_state, triggerName(rule.triggerType),
                    getString(if (rule.enabled) R.string.server_automod_on else R.string.server_automod_off))
                row.root.setOnClickListener { if (!busy) { original = rule; draft = rule; render() } }
                binding.automodList.addView(row.root)
            }
        } else renderEditor()
        binding.automodStatus.text = when {
            editing -> triggerName(draft!!.triggerType)
            rules == null -> getString(R.string.loading)
            rules!!.isEmpty() -> getString(R.string.server_automod_empty)
            else -> getString(R.string.server_automod_count, rules!!.count { it.enabled }, rules!!.size)
        }
        controls()
    }

    private fun renderEditor() {
        val b = bound ?: return
        val rule = draft ?: return
        rendering = true
        fun TextInputLayout.set(value: String) { if (editText?.text.toString() != value) editText?.setText(value) }
        b.automodName.set(rule.name)
        b.automodEnabled.setChecked(rule.enabled, false)
        b.automodKeywords.set(rule.triggerMetadata.keywordFilter.orEmpty().joinToString("\n"))
        b.automodRegex.set(rule.triggerMetadata.regexPatterns.orEmpty().joinToString("\n"))
        b.automodAllowlist.set(rule.triggerMetadata.allowList.orEmpty().joinToString("\n"))
        b.automodMentionLimit.set(rule.triggerMetadata.mentionTotalLimit?.toString().orEmpty())
        b.automodRaid.setChecked(rule.triggerMetadata.mentionRaidProtectionEnabled == true, false)
        listOf(b.automodProfanity, b.automodSexual, b.automodSlurs).forEachIndexed { index, setting ->
            setting.setChecked(index + 1 in rule.triggerMetadata.presets.orEmpty(), false)
        }
        listOf(1 to b.automodBlock, 2 to b.automodAlert, 3 to b.automodTimeout, 4 to b.automodMemberBlock).forEach { (type, setting) ->
            setting.setChecked(rule.actions.any { it.type == type }, false)
        }
        b.automodBlockMessage.set(rule.actions.firstOrNull { it.type == 1 }?.details?.customMessage.orEmpty())
        b.automodTimeoutSeconds.set(rule.actions.firstOrNull { it.type == 3 }?.details?.durationSeconds?.toString().orEmpty())
        rendering = false
        controls()
    }

    private fun readInputs() {
        val b = bound ?: return
        val rule = draft ?: return
        if (!rule.supported) return
        fun TextInputLayout.text() = editText?.text.toString()
        fun TextInputLayout.lines(previous: List<String>?, trim: Boolean = true): List<String>? {
            val value = text().lineSequence().map { if (trim) it.trim() else it }.filter { it.isNotEmpty() }.toList()
            return if (value == previous.orEmpty()) previous else value
        }
        val metadata = when (rule.triggerType) {
            1, 6 -> rule.triggerMetadata.copy(keywordFilter = b.automodKeywords.lines(rule.triggerMetadata.keywordFilter),
                regexPatterns = b.automodRegex.lines(rule.triggerMetadata.regexPatterns, trim = false),
                allowList = b.automodAllowlist.lines(rule.triggerMetadata.allowList))
            4 -> rule.triggerMetadata.copy(presets = listOf(b.automodProfanity, b.automodSexual, b.automodSlurs).mapIndexedNotNull { i, setting -> (i + 1).takeIf { setting.isChecked } },
                allowList = b.automodAllowlist.lines(rule.triggerMetadata.allowList))
            5 -> rule.triggerMetadata.copy(mentionTotalLimit = b.automodMentionLimit.text().toIntOrNull(), mentionRaidProtectionEnabled = b.automodRaid.isChecked)
            else -> rule.triggerMetadata
        }
        val actions = rule.actions.toMutableList()
        fun action(type: Int, setting: CheckedSetting, update: (AutoModActionMetadata) -> AutoModActionMetadata = { it }) {
            val existing = actions.firstOrNull { it.type == type }
            actions.removeAll { it.type == type }
            if (setting.isChecked) {
                val metadata = update(existing?.details ?: AutoModActionMetadata())
                actions.add(AutoModAction(type, if (existing != null && metadata == existing.details) existing.metadata else metadata))
            }
        }
        if (rule.triggerType != 6) action(1, b.automodBlock) {
            it.copy(customMessage = b.automodBlockMessage.text().let { text -> if (text == it.customMessage.orEmpty()) it.customMessage else text })
        }
        action(2, b.automodAlert)
        if (rule.triggerType in listOf(1, 5) && canManage(Permission.MODERATE_MEMBERS)) {
            action(3, b.automodTimeout) { it.copy(durationSeconds = b.automodTimeoutSeconds.text().toIntOrNull()) }
        }
        if (rule.triggerType == 6) action(4, b.automodMemberBlock)
        // Retain existing action order. New actions append in their displayed order.
        val order = rule.actions.map { it.type }
        draft = rule.copy(name = b.automodName.text(), enabled = b.automodEnabled.isChecked,
            triggerMetadata = metadata, actions = actions.sortedBy { order.indexOf(it.type).let { i -> if (i < 0) 100 + it.type else i } })
        controls()
    }

    private fun controls() {
        val b = bound ?: return
        val rule = draft
        val enabled = !busy && canManage()
        val editable = enabled && rule?.supported == true
        b.automodReload.isVisible = !busy && rules == null && rule == null
        b.automodCreate.isEnabled = enabled && rules != null &&
            AutoModRule.TRIGGER_LIMITS.any { (type, max) -> rules.orEmpty().count { it.triggerType == type } < max }
        if (rule == null) return
        fun View.enableTree(value: Boolean) {
            isEnabled = value
            if (this is ViewGroup) for (index in 0 until childCount) getChildAt(index).enableTree(value)
        }
        b.automodEditor.enableTree(editable)
        val canEditActions = editable && (rule.actions.none { it.type == 3 } || canManage(Permission.MODERATE_MEMBERS))
        b.automodUnknown.isVisible = !rule.supported || rule.actions.any { it.type !in 1..4 } || rule.triggerMetadata.extra.isNotEmpty()
        b.automodKeywords.isVisible = rule.triggerType in listOf(1, 6)
        b.automodRegex.isVisible = rule.triggerType in listOf(1, 6)
        b.automodAllowlist.isVisible = rule.triggerType in listOf(1, 4, 6)
        b.automodPresets.isVisible = rule.triggerType == 4
        b.automodMentions.isVisible = rule.triggerType == 5
        b.automodBlock.isVisible = rule.triggerType != 6
        b.automodBlockMessage.isVisible = b.automodBlock.isVisible && b.automodBlock.isChecked
        b.automodAlertChannel.isVisible = b.automodAlert.isChecked
        b.automodTimeout.isVisible = rule.triggerType in listOf(1, 5)
        b.automodTimeoutSeconds.isVisible = b.automodTimeout.isVisible && b.automodTimeout.isChecked
        b.automodMemberBlock.isVisible = rule.triggerType == 6
        val alertId = rule.actions.firstOrNull { it.type == 2 }?.details?.channelId
        b.automodAlertChannel.text = getString(R.string.server_automod_alert_channel,
            alertId?.let { StoreStream.getChannels().getChannel(it) }?.getDisplayName() ?: getString(R.string.channel_select))
        b.automodRoles.text = getString(R.string.server_automod_roles, rule.exemptRoles.size)
        b.automodChannels.text = getString(R.string.server_automod_channels, rule.exemptChannels.size)
        listOf(b.automodName, b.automodKeywords, b.automodRegex, b.automodAllowlist, b.automodMentionLimit,
            b.automodBlockMessage, b.automodAlertChannel, b.automodRoles, b.automodChannels).forEach { it.isEnabled = editable }
        listOf(b.automodEnabled, b.automodProfanity, b.automodSexual, b.automodSlurs, b.automodRaid,
            b.automodBlock, b.automodAlert, b.automodMemberBlock).forEach { it.isEnabled = editable }
        listOf(b.automodBlock, b.automodBlockMessage, b.automodAlert, b.automodAlertChannel,
            b.automodMemberBlock).forEach { it.enableTree(canEditActions) }
        b.automodTimeout.enableTree(editable && canManage(Permission.MODERATE_MEMBERS))
        b.automodTimeoutSeconds.enableTree(editable && canManage(Permission.MODERATE_MEMBERS))
        val validation = runCatching { rule.validate() }.exceptionOrNull()?.message.orEmpty()
        b.automodValidation.text = if (rule.supported) validation else ""
        b.automodSave.isEnabled = editable && validation.isEmpty() && rule != original
        b.automodSave.setIsLoading(busy)
        b.automodReset.isEnabled = enabled && rule != original
        b.automodDelete.isVisible = original != null && rule.supported
        b.automodDelete.isEnabled = editable
    }

    private fun triggerName(type: Int) = when (type) {
        1 -> getString(R.string.server_automod_keyword)
        3 -> getString(R.string.server_automod_spam)
        4 -> getString(R.string.server_automod_preset)
        5 -> getString(R.string.server_automod_mention)
        6 -> getString(R.string.server_automod_profile)
        else -> getString(R.string.server_automod_future, type)
    }
    private fun confirm(title: Int, message: Int, action: () -> Unit) = WidgetNoticeDialog.show(parentFragmentManager,
        headerText = getString(title), bodyText = getString(message), okText = getString(title),
        cancelText = getString(R.string.cancel), listenerMap = mapOf(R.id.notice_ok to { action() }))

    override fun onPause() {
        request?.unsubscribe(); request = null; busy = false; attempted = false
        super.onPause()
    }
    override fun onDestroyView() { bound = null; super.onDestroyView() }

    companion object {
        private const val ARG_GUILD = "GUILD_ID"
        private const val TRIGGER = "automod_trigger"
        private const val ROLES = "automod_roles"
        private const val CHANNELS = "automod_channels"
        private const val ALERT = "automod_alert_channel"
        fun launch(context: Context, guildId: Long) = SettingsNavigation.launch(context,
            WidgetServerSettingsAutoMod::class.java, Intent().putExtra(ARG_GUILD, guildId))
    }
}
