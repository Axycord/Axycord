package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import com.discord.R
import com.discord.api.guild.GuildFeature
import com.discord.api.guild.access.*
import com.discord.api.guild.profile.GuildProfileUpdate
import com.discord.api.permission.Permission
import com.discord.app.AppFragment
import com.discord.databinding.ServerManagementReorderItemBinding
import com.discord.databinding.WidgetServerSettingsAccessBinding
import com.discord.dialogs.SelectorDialog
import com.discord.stores.StoreStream
import com.discord.utilities.guilds.GuildFeatureUpdates
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.widgets.notice.WidgetNoticeDialog
import com.discord.widgets.settings.SettingsNavigation
import rx.Observable

class WidgetServerSettingsAccess : AppFragment(R.layout.widget_server_settings_access) {
    private val guildId get() = mostRecentIntent.getLongExtra(GUILD, 0L)
    private var bound: WidgetServerSettingsAccessBinding? = null
    private var accountId = 0L
    private var busy = false
    private var failed = false
    private var original: GuildVerification? = null
    private var draft: GuildVerification? = null
    private var snapshot: GuildAccessSnapshot? = null
    private var requirements: GuildDiscoveryRequirements? = null
    private var mode = 0
    private var originalMode = 0
    private var gate = false
    private var originalGate = false
    private var age = false
    private var originalAge = false
    private var visibility: Int? = null
    private var originalVisibility: Int? = null
    private var discarded = false
    private val manual get() = snapshot?.features?.contains("MEMBER_VERIFICATION_MANUAL_APPROVAL") == true
    private fun allowed(permission: Long = Permission.MANAGE_GUILD): Boolean {
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        val me = StoreStream.getUsers().getMe()
        return me.id == accountId && PermissionUtils.canAndIsElevated(permission,
            StoreStream.getPermissions().getGuildPermissions()[guildId], me.mfaEnabled, guild.mfaLevel)
    }
    override fun onViewBound(view: View) {
        super.onViewBound(view)
        retainInstance = true
        val b = WidgetServerSettingsAccessBinding.bind(view).also { bound = it }
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        setActionBarTitle(R.string.server_access_title); setActionBarDisplayHomeAsUpEnabled()
        setOnBackPressed(handler = {
            if (busy) true else if (!dirty() || discarded) false else {
                WidgetNoticeDialog.show(parentFragmentManager, headerText = getString(R.string.server_access_title),
                    bodyText = getString(R.string.server_access_discard), okText = getString(R.string.server_management_remove),
                    cancelText = getString(R.string.cancel), listenerMap = mapOf(R.id.notice_ok to { discarded = true; appActivity?.onBackPressed() })); true
            }
        })
        b.accessReload.setOnClickListener {
            if (!dirty()) load() else WidgetNoticeDialog.show(parentFragmentManager,
                headerText = getString(R.string.server_access_title), bodyText = getString(R.string.server_access_discard),
                okText = getString(R.string.retry), cancelText = getString(R.string.cancel), listenerMap = mapOf(R.id.notice_ok to { load() }))
        }
        b.accessInvite.setContainerClickListener { if (editable()) { mode = 0; if (manual) gate = false; render() } }
        b.accessApply.setContainerClickListener { if (editable() && manual) { mode = 1; gate = true; render() } }
        b.accessPublic.setContainerClickListener { if (editable() && allowed(Permission.ADMINISTRATOR) && requirements?.eligible() == true && !age) { mode = 2; render() } }
        b.accessAge.setContainerClickListener { if (editable()) { age = !age; render() } }
        b.accessGate.setContainerClickListener { if (editable()) { gate = !gate; if (manual && mode != 2) mode = if (gate) 1 else 0; render() } }
        b.accessProfile.setContainerClickListener { if (editable() && mode == 1 && visibility in listOf(1, 3)) { visibility = if (visibility == 3) 1 else 3; render() } }
        b.accessAdd.setOnClickListener { if (editable() && draft?.formFields.orEmpty().size < 5) ServerAccessFieldSheet.show(parentFragmentManager, AccessField("TERMS", getString(R.string.server_access_rules)), -1, manual) }
        b.accessPreview.setOnClickListener {
            draft?.let { form -> WidgetNoticeDialog.show(parentFragmentManager, headerText = getString(R.string.server_access_preview),
                bodyText = form.formFields.joinToString("\n\n") { field -> listOfNotNull(field.label, field.description,
                    field.values?.joinToString("\n"), field.choices?.joinToString("\n")).joinToString("\n") }, okText = getString(R.string.okay)) }
        }
        b.accessApplications.setOnClickListener { WidgetServerApplications.launch(it.context, guildId) }
        b.accessSave.setText(getString(R.string.save_changes)); b.accessSave.setOnClickListener { confirmSave() }
        b.accessReset.setOnClickListener { draft = original; mode = originalMode; gate = originalGate; age = originalAge; visibility = originalVisibility; render() }
        parentFragmentManager.setFragmentResultListener(ServerAccessFieldSheet.RESULT, viewLifecycleOwner) { _, result ->
            if (!editable()) return@setFragmentResultListener
            val fields = draft?.formFields.orEmpty().toMutableList()
            val index = result.getInt("index", -1)
            val field = OnboardingSettingsJson.gson.fromJson(result.getString("draft"), AccessField::class.java)
            if (index in fields.indices) { if (result.getBoolean("remove")) fields.removeAt(index) else fields[index] = field }
            else if (!result.getBoolean("remove") && fields.size < 5) fields.add(field)
            draft = draft?.copy(formFields = fields); render()
        }
        render()
    }
    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        StoreStream.getUsers().observeMeId().ui(this).appSubscribe(javaClass) { if (it != accountId) appActivity?.onBackPressed() }
        if (original == null && !busy) load()
    }
    private data class Loaded(val form: GuildVerification, val snapshot: GuildAccessSnapshot, val requirements: GuildDiscoveryRequirements?, val visibility: Int?)
    private fun load() {
        if (!allowed() || busy) return
        busy = true; failed = false; render()
        val form = RestAPI.api.getGuildVerificationAdmin(guildId).map { if (!it.isSuccessful) throw retrofit2.HttpException(it); it.body() ?: GuildVerification() }
        Observable.zip(form, RestAPI.api.getGuildAccessSnapshot(guildId).map { requireNotNull(it.features); it },
            RestAPI.api.getGuildDiscoveryRequirements(guildId).map { it as GuildDiscoveryRequirements? }.onErrorReturn { null },
            RestAPI.api.getGuildProfile(guildId).map { it.visibility as Int? }.onErrorReturn { null }, ::Loaded)
            .restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, errorHandler = { failed = true; busy = false; render() }, onNext = { loaded ->
                if (!allowed()) return@appSubscribe
                original = loaded.form; draft = loaded.form; snapshot = loaded.snapshot; requirements = loaded.requirements
                originalGate = loaded.snapshot.features?.contains("MEMBER_VERIFICATION_GATE_ENABLED") == true; gate = originalGate
                originalMode = when { loaded.snapshot.features?.contains("DISCOVERABLE") == true -> 2; manual && gate -> 1; else -> 0 }; mode = originalMode
                originalAge = loaded.snapshot.ownerConfiguredContentLevel == 3; age = originalAge
                originalVisibility = loaded.visibility; visibility = originalVisibility
                busy = false; render()
            })
    }
    private fun dirty() = draft != original || mode != originalMode || gate != originalGate || age != originalAge || visibility != originalVisibility
    private fun editable() = !busy && !failed && original != null && allowed()
    private fun valid() = draft?.let { it.formFields.size <= 5 && it.formFields.all { field -> field.valid() || field.fieldType !in setOf("TERMS", "TEXT_INPUT", "PARAGRAPH", "MULTIPLE_CHOICE") } &&
        (!gate || it.formFields.isNotEmpty()) && (mode != 1 || manual && gate) && (mode != 2 || !age && (originalMode == 2 || requirements?.eligible() == true && allowed(Permission.ADMINISTRATOR))) } == true
    private fun confirmSave() {
        if (!editable() || !dirty() || !valid()) return
        if (originalGate && !gate) SelectorDialog.show(parentFragmentManager, getString(R.string.server_access_disable_warning),
            arrayOf(getString(R.string.server_access_approve), getString(R.string.server_access_reject), getString(R.string.cancel))) { index ->
            if (index in 0..1) save(if (index == 0) "APPROVED" else "REJECTED")
        } else save(null)
    }
    private fun save(bulkAction: String?) {
        val desired = draft ?: return
        if (!editable() || !valid()) return
        val savedGate = gate; val savedAge = age; val savedMode = mode; val savedVisibility = visibility
        val before = original ?: return
        busy = true; render()
        fun verifyAccess() { check(allowed()) { getString(R.string.channel_settings_access_changed) } }
        var operation = Observable.just(Unit)
        if (before != desired || originalGate != savedGate) operation = operation.flatMap {
            verifyAccess()
            RestAPI.api.updateGuildVerificationAdmin(guildId, GuildVerificationUpdate(enabled = savedGate.takeIf { it != originalGate },
                formFields = desired.formFields.takeIf { it != before.formFields }, bulkAction = bulkAction)).ui().map {
                original = desired; originalGate = savedGate; Unit
            }
        }
        if (savedAge != originalAge) operation = operation.flatMap {
            verifyAccess(); RestAPI.api.updateGuildAccess(guildId, GuildAccessUpdate(if (savedAge) 3 else 0)).ui().map { originalAge = savedAge; Unit }
        }
        if (savedVisibility != originalVisibility && savedVisibility != null) operation = operation.flatMap {
            verifyAccess(); RestAPI.api.updateGuildProfileSettings(guildId, GuildProfileUpdate(visibility = savedVisibility)).ui().map { originalVisibility = savedVisibility; Unit }
        }
        if ((savedMode == 2) != (originalMode == 2)) operation = operation.flatMap {
            verifyAccess(); val enable = if (savedMode == 2) setOf("DISCOVERABLE") else emptySet()
            val disable = if (savedMode != 2) setOf("DISCOVERABLE") else emptySet()
            val eligibility = if (savedMode == 2) RestAPI.api.getGuildDiscoveryRequirements(guildId).map { it.eligible() } else Observable.just(true)
            eligibility.flatMap { eligible ->
                check(eligible && allowed(Permission.ADMINISTRATOR)) { getString(R.string.server_access_discovery_unavailable) }
                requireNotNull(GuildFeatureUpdates.updateCurrent(guildId, enable, disable, requiredPermission = Permission.ADMINISTRATOR))
            }.ui().map { originalMode = savedMode; Unit }
        }
        operation.restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, context = context, errorHandler = { failed = true; render() },
            onTerminated = { busy = false; render() }, onCompleted = { originalMode = savedMode }, onNext = {})
    }
    private fun render() {
        val b = bound ?: return
        b.accessStatus.isVisible = busy || failed || original == null
        b.accessStatus.setText(if (failed) R.string.server_access_failed else R.string.loading)
        b.accessReload.isVisible = failed
        b.accessForm.isVisible = original != null
        b.accessInvite.setChecked(mode == 0, false); b.accessApply.setChecked(mode == 1, false); b.accessPublic.setChecked(mode == 2, false)
        b.accessGate.setChecked(gate, false); b.accessAge.setChecked(age, false); b.accessProfile.setChecked(visibility == 3, false)
        b.accessManualHelp.isVisible = !manual
        b.accessFields.removeAllViews()
        draft?.formFields.orEmpty().forEachIndexed { index, field ->
            val row = ServerManagementReorderItemBinding.inflate(layoutInflater, b.accessFields, false)
            row.reorderTitle.text = field.label; row.reorderDescription.text = field.values?.joinToString("\n") ?: field.fieldType
            row.reorderTitle.setOnClickListener { if (editable() && field.fieldType in setOf("TERMS", "TEXT_INPUT", "PARAGRAPH", "MULTIPLE_CHOICE")) ServerAccessFieldSheet.show(parentFragmentManager, field, index, manual) }
            fun move(to: Int) { if (editable()) { val fields = draft?.formFields.orEmpty().toMutableList(); if (to in fields.indices) { fields.add(to, fields.removeAt(index)); draft = draft?.copy(formFields = fields); render() } } }
            row.reorderUp.setOnClickListener { move(index - 1) }; row.reorderDown.setOnClickListener { move(index + 1) }
            row.reorderRemove.setOnClickListener { if (editable()) { draft = draft?.copy(formFields = draft?.formFields.orEmpty().filterIndexed { i, _ -> i != index }); render() } }
            b.accessFields.addView(row.root)
        }
        b.accessDiscovery.removeAllViews()
        fun requirement(name: String, value: Boolean?, pending: Boolean = false, action: (() -> Unit)? = null) {
            val row = ServerManagementReorderItemBinding.inflate(layoutInflater, b.accessDiscovery, false)
            row.reorderTitle.text = name
            row.reorderDescription.setText(when { pending -> R.string.server_access_pending; value == true -> R.string.server_access_pass; value == false -> R.string.server_access_fail; else -> R.string.server_access_unavailable })
            row.reorderUp.isVisible = false; row.reorderDown.isVisible = false; row.reorderRemove.isVisible = false
            row.reorderTitle.setOnClickListener { action?.invoke() }; b.accessDiscovery.addView(row.root)
        }
        val r = requirements
        requirement(getString(R.string.server_access_safe), r?.safeEnvironment)
        requirement(r?.minimumSize?.let { getString(R.string.server_access_size, it) } ?: getString(R.string.server_access_unavailable), r?.size)
        requirement(r?.minimumAge?.let { getString(R.string.server_access_age_requirement, it) } ?: getString(R.string.server_access_unavailable), r?.age)
        requirement(getString(R.string.server_access_activity), r?.healthy, r?.healthScorePending == true)
        requirement(getString(R.string.server_access_content), r?.nsfwProperties)
        requirement(getString(R.string.server_access_mfa), r?.`protected`) { WidgetServerSettingsSafety.launch(requireContext(), guildId) }
        requirement(getString(R.string.server_access_rules_channel), r?.validRulesChannel)
        fun View.enableTree(enabled: Boolean) { isEnabled = enabled; if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).enableTree(enabled) }
        b.accessForm.enableTree(editable())
        b.accessApply.isEnabled = editable() && manual
        b.accessPublic.isEnabled = editable() && allowed(Permission.ADMINISTRATOR) && r?.eligible() == true && !age
        b.accessProfile.isEnabled = editable() && mode == 1 && visibility in listOf(1, 3)
        b.accessAdd.isEnabled = editable() && draft?.formFields.orEmpty().size < 5
        b.accessApplications.isVisible = allowed(Permission.KICK_MEMBERS)
        b.accessValidation.text = if (valid() || original == null) "" else getString(R.string.server_access_invalid)
        b.accessSave.isEnabled = editable() && dirty() && valid(); b.accessSave.setIsLoading(busy)
        for (i in 0 until b.accessFields.childCount) {
            val row = ServerManagementReorderItemBinding.bind(b.accessFields.getChildAt(i))
            row.reorderUp.isEnabled = editable() && i > 0; row.reorderDown.isEnabled = editable() && i < b.accessFields.childCount - 1
        }
    }
    override fun onPause() { if (busy) { busy = false; failed = true }; super.onPause() }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        private const val GUILD = "GUILD_ID"
        fun launch(context: Context, guildId: Long) = SettingsNavigation.launch(context, WidgetServerSettingsAccess::class.java, Intent().putExtra(GUILD, guildId))
    }
}
