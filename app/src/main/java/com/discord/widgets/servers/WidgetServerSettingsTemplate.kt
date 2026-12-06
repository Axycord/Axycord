package com.discord.widgets.servers

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.discord.R
import com.discord.api.guild.GuildTemplateUpdate
import com.discord.api.permission.Permission
import com.discord.app.AppFragment
import com.discord.app.appViewModels
import com.discord.databinding.WidgetServerSettingsTemplateBinding
import com.discord.models.domain.ModelGuildTemplate
import com.discord.stores.StoreStream
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.utilities.view.extensions.addBindedTextWatcher
import com.discord.widgets.notice.WidgetNoticeDialog
import com.discord.widgets.settings.SettingsNavigation
import com.discord.widgets.settings.StatefulViews
import rx.Observable
import rx.Subscription

class WidgetServerSettingsTemplate : AppFragment(R.layout.widget_server_settings_template) {
    private val guildId get() = arguments?.getLong(ARG_GUILD) ?: mostRecentIntent.getLongExtra(ARG_GUILD, 0L)
    private val viewModel: ServerSettingsOverviewViewModel by appViewModels { ServerSettingsOverviewViewModel(guildId) }
    private val state = StatefulViews(R.id.template_title, R.id.template_description)
    private var bound: WidgetServerSettingsTemplateBinding? = null
    private var templates: List<ModelGuildTemplate> = emptyList()
    private var selectedCode: String? = null
    private var loaded = false
    private var attempted = false
    private var busy = false
    private var request: Subscription? = null
    private var accountId = 0L
    private val selected get() = templates.firstOrNull { it.code == selectedCode } ?: templates.firstOrNull()

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        retainInstance = true
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        val binding = WidgetServerSettingsTemplateBinding.bind(view).also { bound = it }
        setActionBarTitle(R.string.server_template_page)
        setActionBarDisplayHomeAsUpEnabled()
        state.setupUnsavedChangesConfirmation(this)
        state.addOptionalFields(binding.templateDescription)
        state.setupTextWatcherWithSaveAction(this, null, binding.templateTitle, binding.templateDescription)
        binding.templateTitle.addBindedTextWatcher(this) { updateControls() }
        binding.templateDescription.addBindedTextWatcher(this) { updateControls() }
        binding.templateReload.setOnClickListener { load() }
        binding.templateReset.setOnClickListener { state.clear(true); render() }
        binding.templateSave.setOnClickListener { save() }
        binding.templateCopy.setOnClickListener {
            selected?.let { template ->
                (requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText(getString(R.string.server_template_page), link(template)))
            }
        }
        binding.templateSync.setOnClickListener {
            val template = selected ?: return@setOnClickListener
            confirm(R.string.server_template_sync, R.string.server_template_sync_confirm) {
                perform { RestAPI.api.syncGuildTemplate(guildId, template.code).map { updated ->
                    templates.map { if (it.code == updated.code) updated else it }
                } }
            }
        }
        binding.templateDelete.setOnClickListener {
            val template = selected ?: return@setOnClickListener
            confirm(R.string.server_template_delete, R.string.server_template_delete_confirm) {
                perform { RestAPI.api.deleteGuildTemplate(guildId, template.code).map {
                    templates.filterNot { it.code == template.code }
                } }
            }
        }
        binding.templateSelect.setOnClickListener {
            AlertDialog.Builder(requireContext()).setTitle(R.string.server_template_page)
                .setItems(templates.map { it.name }.toTypedArray()) { _, index ->
                    val choose = { selectedCode = templates[index].code; state.clear(true); render() }
                    if (hasEdits()) confirm(R.string.server_template_page, R.string.server_template_discard, choose)
                    else choose()
                }.show()
        }
        if (loaded) render()
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        StoreStream.getUsers().observeMe().ui(this).appSubscribe(javaClass) {
            if (it.id != accountId) {
                request?.unsubscribe()
                templates = emptyList()
                state.clear(true)
                appActivity?.onBackPressed()
            }
        }
        viewModel.observeViewState().ui(this).appSubscribe(javaClass) { model ->
            when (model) {
                is ServerSettingsOverviewViewModel.ViewState.Unauthorized -> appActivity?.onBackPressed()
                is ServerSettingsOverviewViewModel.ViewState.Loaded -> {
                    setActionBarSubtitle(model.guild.name)
                    if (!attempted) load()
                    updateControls()
                }
                else -> Unit
            }
        }
    }

    private fun load() = perform(clearDraft = false) { RestAPI.api.getGuildTemplates(guildId) }

    private fun canManage(): Boolean {
        if (StoreStream.getUsers().getMe().id != accountId) return false
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        val me = StoreStream.getUsers().getMe()
        return PermissionUtils.canAndIsElevated(Permission.MANAGE_GUILD,
            StoreStream.getPermissions().getGuildPermissions()[guildId], me.mfaEnabled, guild.mfaLevel)
    }

    private fun save() {
        val binding = bound ?: return
        val title = binding.templateTitle.editText?.text.toString().trim()
        val description = binding.templateDescription.editText?.text.toString()
        val body = GuildTemplateUpdate(title, description)
        if (runCatching { body.validate() }.isFailure) return
        val template = selected
        perform {
            if (template == null) RestAPI.api.createGuildTemplate(guildId, body).map(::listOf)
            else RestAPI.api.updateGuildTemplate(guildId, template.code, GuildTemplateUpdate(
                name = title.takeIf { it != template.name },
                description = description.takeIf { it != template.description.orEmpty() },
            )).map { updated -> templates.map { if (it.code == updated.code) updated else it } }
        }
    }

    private fun perform(clearDraft: Boolean = true, operation: () -> Observable<List<ModelGuildTemplate>>) {
        if (busy || !canManage()) return
        attempted = true
        busy = true
        updateControls()
        operation().restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass,
            context = context,
            subscriptionHandler = { request = it },
            errorHandler = {
                if (!loaded) bound?.templateStatus?.setText(R.string.server_template_failed)
            },
            onTerminated = { busy = false; request = null; updateControls() },
            onNext = { result ->
                templates = result
                loaded = true
                if (clearDraft) state.clear(true)
                render()
            },
        )
    }

    private fun render() {
        val binding = bound ?: return
        val template = selected
        binding.templateTitle.editText?.setText(state.get(R.id.template_title, template?.name.orEmpty()))
        binding.templateDescription.editText?.setText(state.get(R.id.template_description, template?.description.orEmpty()))
        binding.templateSelect.text = template?.name
        binding.templateStatus.setText(when {
            template?.isDirty == true -> R.string.server_template_dirty
            template != null -> R.string.server_template_ready
            else -> R.string.server_template_empty
        })
        binding.templateLink.text = template?.let(::link)
        updateControls()
    }

    private fun hasEdits() = state.getIfChanged<String>(R.id.template_title) != null ||
        state.getIfChanged<String>(R.id.template_description) != null

    private fun updateControls() {
        val binding = bound ?: return
        val enabled = loaded && !busy && canManage()
        val hasTemplate = selected != null
        binding.templateTitle.isEnabled = enabled
        binding.templateDescription.isEnabled = enabled
        val valid = binding.templateTitle.editText?.text.toString().trim().length in 1..100 &&
            binding.templateDescription.editText?.text.toString().length <= 120
        binding.templateSave.setText(getString(if (hasTemplate) R.string.save_changes else R.string.server_template_generate))
        binding.templateSave.isEnabled = enabled && valid && (!hasTemplate || hasEdits())
        binding.templateSave.setIsLoading(busy)
        binding.templateReset.isEnabled = enabled && hasEdits()
        binding.templateSelect.isVisible = templates.size > 1
        binding.templateSelect.isEnabled = enabled
        binding.templateReload.isVisible = !loaded && !busy
        listOf(binding.templateCopy, binding.templateSync, binding.templateDelete, binding.templateLink).forEach {
            it.isVisible = loaded && hasTemplate
            it.isEnabled = enabled
        }
    }

    private fun confirm(title: Int, message: Int, action: () -> Unit) = WidgetNoticeDialog.show(
        parentFragmentManager, headerText = getString(title), bodyText = getString(message),
        okText = getString(title), cancelText = getString(R.string.cancel),
        listenerMap = mapOf(R.id.notice_ok to { action() }),
    )

    override fun onPause() {
        request?.unsubscribe()
        request = null
        busy = false
        attempted = false
        super.onPause()
    }

    override fun onDestroyView() {
        request?.unsubscribe()
        request = null
        busy = false
        bound = null
        super.onDestroyView()
    }

    companion object {
        private const val ARG_GUILD = "GUILD_ID"
        private fun link(template: ModelGuildTemplate) = "https://discord.new/${template.code}"
        fun launch(context: Context, guildId: Long) = SettingsNavigation.launch(
            context, WidgetServerSettingsTemplate::class.java, Intent().putExtra(ARG_GUILD, guildId),
        )
    }
}
