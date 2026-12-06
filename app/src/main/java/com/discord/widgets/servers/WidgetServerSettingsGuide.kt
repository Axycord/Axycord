package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.discord.R
import com.discord.api.guild.GuildFeature
import com.discord.api.guild.guide.*
import com.discord.api.permission.Permission
import com.discord.app.AppFragment
import com.discord.app.appViewModels
import com.discord.databinding.ServerManagementReorderItemBinding
import com.discord.databinding.WidgetServerSettingsGuideBinding
import com.discord.dialogs.ImageUploadDialog
import com.discord.media_picker.MediaPicker
import com.discord.nullserializable.NullSerializable
import com.discord.stores.StoreStream
import com.discord.stores.StoreGuildGuide
import com.discord.utilities.guilds.GuildManagementEligibility
import com.discord.utilities.icon.IconUtils
import com.discord.utilities.images.MGImages
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.widgets.notice.WidgetNoticeDialog
import com.discord.widgets.settings.SettingsNavigation
import rx.Observable

class WidgetServerSettingsGuide : AppFragment(R.layout.widget_server_settings_guide) {
    private val guildId get() = arguments?.getLong(ARG_GUILD) ?: mostRecentIntent.getLongExtra(ARG_GUILD, 0L)
    private val viewModel: ServerSettingsOverviewViewModel by appViewModels { ServerSettingsOverviewViewModel(guildId) }
    private var bound: WidgetServerSettingsGuideBinding? = null
    private var original: GuildGuideSettings? = null
    private var draft: GuildGuideSettings? = null
    private var data: StoreGuildGuide.State? = null
    private var accountId = 0L
    private var busy = false
    private var refreshOnResume = false
    private var rendering = false
    private var discardConfirmed = false
    private var imageKind = HEADER
    private var imageCallback: ((String) -> Unit)? = null
    private val dismissed = mutableSetOf<Long>()

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        retainInstance = true
        val b = WidgetServerSettingsGuideBinding.bind(view).also { bound = it }
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        setActionBarTitle(R.string.server_guide_page); setActionBarDisplayHomeAsUpEnabled()
        setOnBackPressed(handler = {
            when {
                busy -> true
                original == draft || discardConfirmed -> false
                else -> { confirm(R.string.server_guide_page, R.string.server_guide_discard) { discardConfirmed = true; appActivity?.onBackPressed() }; true }
            }
        })
        b.guideReload.setOnClickListener {
            val reload = { original = null; draft = null; StoreStream.getGuildGuide().refresh(guildId) }
            if (draft != original) confirm(R.string.server_guide_page, R.string.server_guide_discard, reload) else reload()
        }
        b.guideEnabled.setContainerClickListener { edit { it.copy(enabled = !it.enabled) } }
        b.guideWelcome.editText?.doAfterTextChanged {
            if (!rendering && !busy) { draft = draft?.let { settings -> settings.copy(welcomeMessage = settings.welcomeMessage.copy(message = it.toString())) }; controls() }
        }
        b.guideAuthors.setOnClickListener {
            ServerManagementSelectionSheet.show(parentFragmentManager, AUTHORS, getString(R.string.server_guide_welcome),
                authorOptions(), draft?.welcomeMessage?.authorIds.orEmpty(), 10)
        }
        b.guideWelcomeRemove.setOnClickListener { edit { it.copy(welcomeMessage = it.welcomeMessage.copy(authorIds = emptyList(), message = "")) } }
        b.guideTaskAdd.setOnClickListener { openNode(false) }
        b.guideResourceAdd.setOnClickListener { openNode(true) }
        b.guideRulesAdd.setOnClickListener {
            val id = StoreStream.getGuilds().getGuild(guildId)?.rulesChannelId ?: return@setOnClickListener
            openNode(false, GuideNodeEditorState(id, getString(R.string.server_guide_read_rules), "", 0, null, null, emptyMap()))
        }
        b.guideRecommendationsDismiss.setOnClickListener { dismissed.addAll(recommendations().map { it.id }); render() }
        b.guideBannerChange.setOnClickListener {
            val guild = StoreStream.getGuilds().getGuild(guildId) ?: return@setOnClickListener
            if (!guild.hasFeature(GuildFeature.BANNER)) com.discord.widgets.servers.guildboost.WidgetGuildBoost.create(it.context, guildId)
            else chooseImage(HEADER, 0)
        }
        b.guideBannerRemove.setOnClickListener { confirm(R.string.server_guide_remove_image, R.string.server_guide_remove_image) { uploadImage(HEADER, 0, null) } }
        b.guideSave.setText(getString(R.string.save_changes)); b.guideSave.setOnClickListener { save() }
        b.guideReset.setOnClickListener { draft = original; render() }
        parentFragmentManager.setFragmentResultListener(AUTHORS, viewLifecycleOwner) { _, result ->
            edit { it.copy(welcomeMessage = it.welcomeMessage.copy(authorIds = result.getLongArray(ServerManagementSelectionSheet.RESULT_IDS)?.toList().orEmpty())) }
        }
        listOf(TASK, RESOURCE).forEach { key -> parentFragmentManager.setFragmentResultListener(key, viewLifecycleOwner) { _, result ->
            if (!canManage() || busy) return@setFragmentResultListener
            val node = OnboardingSettingsJson.gson.fromJson(result.getString("draft"), GuideNodeEditorState::class.java)
            val previousId = result.getLong("previous", node.channelId)
            val remove = result.getBoolean("remove")
            edit { settings ->
                if (key == TASK) {
                    val index = settings.newMemberActions.indexOfFirst { it.channelId == previousId }
                    val nodes = settings.newMemberActions.filterNot { it.channelId == previousId }.toMutableList()
                    if (!remove) nodes.add(if (index < 0) nodes.size else index.coerceAtMost(nodes.size), node.task())
                    settings.copy(newMemberActions = nodes)
                } else {
                    val index = settings.resourceChannels.indexOfFirst { it.channelId == previousId }
                    val nodes = settings.resourceChannels.filterNot { it.channelId == previousId }.toMutableList()
                    if (!remove) nodes.add(if (index < 0) nodes.size else index.coerceAtMost(nodes.size), node.resource())
                    settings.copy(resourceChannels = nodes)
                }
            }
            when (result.getInt("image")) {
                1 -> chooseImage(if (key == TASK) TASK else RESOURCE, node.channelId)
                2 -> uploadImage(if (key == TASK) TASK else RESOURCE, node.channelId, null)
            }
        } }
        render()
    }
    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        if (refreshOnResume) { refreshOnResume = false; StoreStream.getGuildGuide().refresh(guildId) }
        viewModel.observeViewState().ui(this).appSubscribe(javaClass) { state ->
            if (StoreStream.getUsers().getMe().id != accountId || state is ServerSettingsOverviewViewModel.ViewState.Unauthorized) appActivity?.onBackPressed()
            else if (state is ServerSettingsOverviewViewModel.ViewState.Loaded) { setActionBarSubtitle(state.guild.name); render() }
        }
        StoreStream.getGuildGuide().observe(guildId).ui(this).appSubscribe(javaClass) { state ->
            data = state
            if (state?.settings != null && (original == null || draft == original)) { original = state.settings; draft = original }
            render()
        }
    }
    private fun canManage(): Boolean {
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        val me = StoreStream.getUsers().getMe()
        return me.id == accountId && guild.hasFeature(GuildFeature.COMMUNITY) && PermissionUtils.canAndIsElevated(
            Permission.MANAGE_GUILD, StoreStream.getPermissions().getGuildPermissions()[guildId], me.mfaEnabled, guild.mfaLevel)
    }
    private fun authorOptions(): List<Pair<Long, String>> {
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return emptyList()
        val roles = StoreStream.getGuilds().getRoles()[guildId].orEmpty()
        val users = StoreStream.getUsers()
        val members = StoreStream.getGuilds().getMembers()[guildId].orEmpty()
        return (members.keys + accountId).distinct().filter { id ->
            val permission = if (id == accountId) StoreStream.getPermissions().getGuildPermissions()[guildId]
                else PermissionUtils.computeGuildPermissions(id, guildId, guild.ownerId, members[id], roles)
            PermissionUtils.can(Permission.MANAGE_GUILD, permission) || PermissionUtils.can(Permission.MANAGE_ROLES, permission)
        }.map { id -> id to (users.getUsers()[id]?.let { it.globalName ?: it.username } ?: getString(R.string.server_management_unavailable_item, id)) }
    }
    private fun edit(change: (GuildGuideSettings) -> GuildGuideSettings) { if (!busy && canManage()) { draft = draft?.let(change); render() } }
    private fun openNode(resource: Boolean, existing: GuideNodeEditorState? = null) {
        if (busy || !canManage()) return
        val node = existing ?: GuideNodeEditorState(0, "", "", if (resource) null else 0, null, null, emptyMap())
        val saved = if (resource) original?.resourceChannels?.map { it.channelId } else original?.newMemberActions?.map { it.channelId }
        ServerGuideNodeEditorSheet.show(parentFragmentManager, if (resource) RESOURCE else TASK, guildId, node,
            existing != null && (if (resource) draft?.resourceChannels?.any { it.channelId == node.channelId } else draft?.newMemberActions?.any { it.channelId == node.channelId }) == true,
            saved.orEmpty())
    }
    private fun validation(settings: GuildGuideSettings): String? {
        val welcome = settings.welcomeMessage
        if (welcome.message.isNotEmpty() && (welcome.message.length !in 7..300 || welcome.authorIds.isEmpty() || welcome.authorIds.size > 10)) return getString(R.string.server_guide_missing_author)
        val channels = StoreStream.getChannels().getChannelsForGuild(guildId)
        if (settings.newMemberActions.size > 5 || settings.enabled && settings.newMemberActions.size < 3 ||
            settings.newMemberActions.map { it.channelId }.distinct().size != settings.newMemberActions.size || settings.newMemberActions.any {
                it.title.isBlank() || it.title.length > 60 || it.description.length > 200 || channels[it.channelId]?.let { channel ->
                    if (it.actionType == 1) GuildManagementEligibility.chattableChannel(guildId, channel) else GuildManagementEligibility.publicChannel(guildId, channel)
                } != true
            }) return getString(R.string.server_guide_invalid_task)
        if (settings.resourceChannels.size > 7 || settings.resourceChannels.map { it.channelId }.distinct().size != settings.resourceChannels.size || settings.resourceChannels.any {
                it.title.isBlank() || it.title.length > 60 || it.description.orEmpty().length > 200 ||
                    channels[it.channelId]?.let { channel -> GuildManagementEligibility.resourceChannel(guildId, channel) } != true
            }) return getString(R.string.server_guide_invalid_resource)
        return null
    }
    private fun save() {
        val settings = draft ?: return
        val previous = original ?: return
        if (busy || !canManage() || settings == previous || validation(settings) != null) return
        busy = true; controls()
        RestAPI.api.updateGuildGuide(guildId, settings.updateFrom(previous)).restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass,
            context = context, onTerminated = { busy = false; controls() }, onNext = { saved ->
                if (StoreStream.getUsers().getMe().id == accountId) {
                    original = saved; draft = saved; StoreStream.getGuildGuide().acceptSettings(guildId, saved, accountId); render()
                }
            })
    }
    private fun recommendations() = StoreStream.getChannels().getChannelsForGuild(guildId).values.filter { channel ->
        GuildManagementEligibility.resourceChannel(guildId, channel) && channel.id !in dismissed && draft?.resourceChannels?.none { it.channelId == channel.id } == true
    }.sortedBy { it.position }
    private fun render() {
        val b = bound ?: return
        val settings = draft
        b.guideForm.isVisible = settings != null
        b.guideStatus.setText(when {
            !canManage() -> R.string.server_onboarding_community_required
            data?.failed == true -> R.string.server_guide_unavailable
            settings == null -> R.string.loading
            settings.enabled -> R.string.server_onboarding_on
            else -> R.string.server_onboarding_off
        })
        b.guideReload.isVisible = data?.failed == true
        if (settings == null) return
        rendering = true
        b.guideEnabled.setChecked(settings.enabled, false)
        if (b.guideWelcome.editText?.text.toString() != settings.welcomeMessage.message) b.guideWelcome.editText?.setText(settings.welcomeMessage.message)
        rendering = false
        b.guideAuthors.text = getString(R.string.server_guide_welcome_authors, settings.welcomeMessage.authorIds.size)
        val guild = StoreStream.getGuilds().getGuild(guildId)
        val header = if (data?.metadata != null) data?.metadata?.homeHeader else guild?.homeHeader
        b.guideBanner.isVisible = header != null; IconUtils.setIcon(b.guideBanner, IconUtils.getGuildGuideHeader(guildId, header))
        b.guideBannerRemove.isVisible = header != null && guild?.hasFeature(GuildFeature.BANNER) == true
        b.guideBannerChange.setText(if (guild?.hasFeature(GuildFeature.BANNER) == true) R.string.server_guide_change_image else R.string.server_profile_unlock)
        b.guideTasks.removeAllViews(); b.guideResources.removeAllViews(); b.guideRecommendations.removeAllViews()
        settings.newMemberActions.forEachIndexed { index, task ->
            nodeRow(GuideNodeEditorState(task.channelId, task.title, task.description, task.actionType, task.emoji, task.icon, task.extra), index, false)
        }
        settings.resourceChannels.forEachIndexed { index, resource ->
            nodeRow(GuideNodeEditorState(resource.channelId, resource.title, resource.description.orEmpty(), null, resource.emoji, resource.icon, resource.extra), index, true)
        }
        recommendations().forEach { channel ->
            val row = ServerManagementReorderItemBinding.inflate(layoutInflater, b.guideRecommendations, false)
            row.reorderTitle.text = channel.name
            row.reorderUp.isVisible = false; row.reorderDown.isVisible = false
            row.reorderRemove.setText(R.string.server_guide_dismiss)
            row.reorderRemove.setOnClickListener { dismissed.add(channel.id); render() }
            row.root.setOnClickListener { openNode(true, GuideNodeEditorState(channel.id, channel.name.orEmpty(), "", null, null, null, emptyMap())) }
            b.guideRecommendations.addView(row.root)
        }
        controls()
    }
    private fun nodeRow(node: GuideNodeEditorState, index: Int, resource: Boolean) {
        val b = bound ?: return
        val parent = if (resource) b.guideResources else b.guideTasks
        val row = ServerManagementReorderItemBinding.inflate(layoutInflater, parent, false)
        row.reorderTitle.text = node.title; row.reorderDescription.text = node.description
        row.reorderImage.isVisible = node.icon != null; IconUtils.setIcon(row.reorderImage, IconUtils.getGuildGuideIcon(guildId, node.icon))
        row.root.setOnClickListener { if (resource || (node.actionType ?: -1) in 0..1) openNode(resource, node) }
        row.reorderUp.setOnClickListener { move(index, index - 1, resource) }
        row.reorderDown.setOnClickListener { move(index, index + 1, resource) }
        row.reorderRemove.setOnClickListener { edit { if (resource) it.copy(resourceChannels = it.resourceChannels.filterNot { value -> value.channelId == node.channelId })
            else it.copy(newMemberActions = it.newMemberActions.filterNot { value -> value.channelId == node.channelId }) } }
        parent.addView(row.root)
    }
    private fun move(from: Int, to: Int, resource: Boolean) = edit { settings ->
        if (resource) {
            val nodes = settings.resourceChannels.toMutableList(); if (from in nodes.indices && to in nodes.indices) nodes.add(to, nodes.removeAt(from)); settings.copy(resourceChannels = nodes)
        } else {
            val nodes = settings.newMemberActions.toMutableList(); if (from in nodes.indices && to in nodes.indices) nodes.add(to, nodes.removeAt(from)); settings.copy(newMemberActions = nodes)
        }
    }
    private fun controls() {
        val b = bound ?: return
        val enabled = canManage() && !busy
        fun View.enableTree(value: Boolean) { isEnabled = value; if (this is ViewGroup) for (index in 0 until childCount) getChildAt(index).enableTree(value) }
        b.guideForm.enableTree(enabled)
        val settings = draft
        b.guideTaskAdd.isEnabled = enabled && settings != null && settings.newMemberActions.size < 5
        b.guideRulesAdd.isEnabled = b.guideTaskAdd.isEnabled && StoreStream.getGuilds().getGuild(guildId)?.rulesChannelId?.let { id -> settings?.newMemberActions?.none { it.channelId == id } } == true
        b.guideResourceAdd.isEnabled = enabled && settings != null && settings.resourceChannels.size < 7
        val error = settings?.let(::validation)
        b.guideValidation.text = error.orEmpty()
        b.guideSave.isEnabled = enabled && settings != original && error == null
        b.guideSave.setIsLoading(busy)
        listOf(b.guideTasks, b.guideResources).forEach { list -> for (index in 0 until list.childCount) {
            val row = ServerManagementReorderItemBinding.bind(list.getChildAt(index))
            row.reorderUp.isEnabled = enabled && index > 0; row.reorderDown.isEnabled = enabled && index < list.childCount - 1
        } }
    }
    private fun chooseImage(kind: String, channelId: Long) {
        if (!canManage() || busy) return
        imageKind = kind
        imageCallback = { uploadImage(kind, channelId, it) }; openMediaChooser()
    }
    override fun onImageChosen(uri: Uri, mimeType: String) {
        super.onImageChosen(uri, mimeType)
        ImageUploadDialog.show(parentFragmentManager, uri, provider(), mimeType, imageCallback,
            if (imageKind == HEADER) ImageUploadDialog.PreviewType.SERVER_GUIDE_HEADER else ImageUploadDialog.PreviewType.GUILD_SUBSCRIPTION_ROLE_AVATAR)
    }
    override fun onImageCropped(uri: Uri, mimeType: String) { super.onImageCropped(uri, mimeType); MGImages.requestDataUrl(context, uri, mimeType, imageCallback) }
    private fun provider() = object : MediaPicker.Provider {
        override fun requireContext() = this@WidgetServerSettingsGuide.requireContext()
        override fun getImageFile() = imageFile
        override fun startActivityForResult(intent: Intent, requestCode: Int) = this@WidgetServerSettingsGuide.startActivityForResult(intent, requestCode)
    }
    private fun uploadImage(kind: String, channelId: Long, value: String?) {
        if (!canManage() || busy) return
        val encoded = value?.let { NullSerializable.Value(it) } ?: NullSerializable.Null<String>()
        busy = true; controls()
        val operation: Observable<Unit> = when (kind) {
            HEADER -> RestAPI.api.updateGuildGuideHeader(guildId, GuildGuideHeaderUpdate(encoded)).map {
                StoreStream.getGuildGuide().acceptMetadata(guildId, it, accountId); Unit
            }
            TASK -> RestAPI.api.updateGuildGuideTaskIcon(guildId, channelId, GuildGuideIconUpdate(encoded)).observeOn(rx.android.schedulers.AndroidSchedulers.mainThread()).map { saved ->
                if (StoreStream.getUsers().getMe().id != accountId) return@map Unit
                original = original?.let { it.copy(newMemberActions = it.newMemberActions.map { task -> if (task.channelId == channelId) task.copy(icon = saved.icon) else task }) }
                draft = draft?.let { it.copy(newMemberActions = it.newMemberActions.map { task -> if (task.channelId == channelId) task.copy(icon = saved.icon) else task }) }; Unit
            }
            else -> RestAPI.api.updateGuildGuideResourceIcon(guildId, channelId, GuildGuideIconUpdate(encoded)).observeOn(rx.android.schedulers.AndroidSchedulers.mainThread()).map { saved ->
                if (StoreStream.getUsers().getMe().id != accountId) return@map Unit
                original = original?.let { it.copy(resourceChannels = it.resourceChannels.map { resource -> if (resource.channelId == channelId) resource.copy(icon = saved.icon) else resource }) }
                draft = draft?.let { it.copy(resourceChannels = it.resourceChannels.map { resource -> if (resource.channelId == channelId) resource.copy(icon = saved.icon) else resource }) }; Unit
            }
        }
        operation.restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, context = context,
            onTerminated = { busy = false; if (bound != null) render() }, onNext = {
                original?.let { StoreStream.getGuildGuide().acceptSettings(guildId, it, accountId) }
            })
    }
    private fun confirm(title: Int, body: Int, action: () -> Unit) = WidgetNoticeDialog.show(parentFragmentManager,
        headerText = getString(title), bodyText = getString(body), okText = getString(title), cancelText = getString(R.string.cancel), listenerMap = mapOf(R.id.notice_ok to { action() }))
    override fun onPause() { if (busy) { busy = false; refreshOnResume = true }; super.onPause() }
    override fun onDestroyView() { bound = null; busy = false; super.onDestroyView() }
    companion object {
        private const val ARG_GUILD = "GUILD_ID"
        private const val AUTHORS = "guide_authors"
        private const val TASK = "guide_task"
        private const val RESOURCE = "guide_resource"
        private const val HEADER = "guide_header"
        fun launch(context: Context, guildId: Long) = SettingsNavigation.launch(context, WidgetServerSettingsGuide::class.java, Intent().putExtra(ARG_GUILD, guildId))
    }
}
