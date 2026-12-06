package com.discord.widgets.servers

import android.content.Context
import android.content.Intent
import android.view.View
import androidx.core.view.isVisible
import com.discord.R
import com.discord.api.guild.access.*
import com.discord.api.permission.Permission
import com.discord.app.AppActivity
import com.discord.app.AppFragment
import com.discord.databinding.ServerManagementReorderItemBinding
import com.discord.databinding.WidgetServerApplicationsBinding
import com.discord.dialogs.SelectorDialog
import com.discord.stores.StoreStream
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.widgets.notice.WidgetNoticeDialog
import com.discord.widgets.settings.SettingsNavigation
import com.discord.widgets.user.usersheet.WidgetUserSheet

/** Administrative requests are kept separate from the authenticated member's join-request store. */
class WidgetServerApplications : AppFragment(R.layout.widget_server_applications) {
    private val guildId get() = mostRecentIntent.getLongExtra(GUILD, 0L)
    private var bound: WidgetServerApplicationsBinding? = null
    private var accountId = 0L
    private var status = "SUBMITTED"
    private var rows = emptyList<GuildApplication>()
    private var total: Int? = null
    private var cursor: Long? = null
    private var exhausted = false
    private var loaded = false
    private var failed = false
    private var busy = false
    private fun allowed(): Boolean {
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        val me = StoreStream.getUsers().getMe()
        return me.id == accountId && PermissionUtils.canAndIsElevated(Permission.KICK_MEMBERS,
            StoreStream.getPermissions().getGuildPermissions()[guildId], me.mfaEnabled, guild.mfaLevel)
    }
    override fun onViewBound(view: View) {
        super.onViewBound(view)
        retainInstance = true
        val b = WidgetServerApplicationsBinding.bind(view).also { bound = it }
        if (accountId == 0L) accountId = StoreStream.getUsers().getMe().id
        setActionBarTitle(R.string.server_access_applications); setActionBarDisplayHomeAsUpEnabled()
        b.applicationsMore.setOnClickListener { load() }
        b.applicationsFilter.setOnClickListener {
            if (!busy) SelectorDialog.show(parentFragmentManager, getString(R.string.server_access_applications),
                arrayOf(getString(R.string.server_access_pending), getString(R.string.server_access_approved), getString(R.string.server_access_rejected))) { index ->
                status = listOf("SUBMITTED", "APPROVED", "REJECTED")[index]; reset(); load()
            }
        }
        render()
    }
    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        StoreStream.getPermissions().observePermissionsForGuild(guildId).ui(this).appSubscribe(javaClass) {
            if (!allowed()) appActivity?.onBackPressed() else if (!loaded && !busy) load()
        }
        StoreStream.getUsers().observeMeId().ui(this).appSubscribe(javaClass) { if (it != accountId) appActivity?.onBackPressed() }
    }
    private fun reset() { rows = emptyList(); total = null; cursor = null; exhausted = false; loaded = false; failed = false }
    private fun load() {
        if (busy || exhausted || !allowed()) return
        busy = true; failed = false; render()
        RestAPI.api.getGuildApplications(guildId, status, PAGE, cursor).restSubscribeOn(retry = false).ui(this)
            .appSubscribe(javaClass, errorHandler = { busy = false; failed = true; render() }, onNext = { response ->
                busy = false
                if (!allowed()) return@appSubscribe
                val incoming = response.guildJoinRequests.filter { it.guildId == guildId }
                val next = incoming.minOfOrNull { it.joinRequestId }
                exhausted = incoming.size < PAGE || next == null || next == cursor
                cursor = next ?: cursor; total = response.total ?: total
                rows = (rows + incoming).distinctBy { it.joinRequestId }; loaded = true; render()
            })
    }
    private fun decision(row: GuildApplication, action: String, reason: String? = null) {
        if (!allowed() || busy || row.applicationStatus !in listOf("SUBMITTED", "PENDING")) return
        WidgetNoticeDialog.show(parentFragmentManager, headerText = getString(if (action == "APPROVED") R.string.server_access_approve else R.string.server_access_reject),
            bodyText = row.user?.username.orEmpty(), okText = getString(R.string.confirm), cancelText = getString(R.string.cancel),
            listenerMap = mapOf(R.id.notice_ok to {
                if (allowed() && !busy) {
                    busy = true; render()
                    var reload = false
                    RestAPI.api.decideGuildApplication(guildId, row.joinRequestId, GuildApplicationDecision(action, reason))
                        .restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, context = context,
                            onTerminated = { busy = false; if (reload && allowed()) load() else render() }, onNext = {
                                if (allowed()) { reset(); reload = true }
                            })
                }
            }))
    }
    private fun reject(row: GuildApplication) {
        WidgetNoticeDialog.showInputModal(appActivity ?: return, getString(R.string.server_access_reject), "", getString(R.string.reason),
            inputValidator = { if (it.length > 160) getString(R.string.server_access_reason_limit) else null },
            onOKClicked = { _, reason -> decision(row, "REJECTED", reason.takeIf(String::isNotBlank)) })
    }
    private fun message(row: GuildApplication) {
        if (!allowed() || busy) return
        busy = true; render()
        RestAPI.api.interviewGuildApplication(row.joinRequestId).restSubscribeOn(retry = false).ui(this)
            .appSubscribe(javaClass, context = context, onTerminated = { busy = false; render() }, onNext = { channel ->
                if (!allowed()) return@appSubscribe
                StoreStream.selectChannel(0L, channel.id)
                startActivity(Intent(requireContext(), AppActivity.Main::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                activity?.finish()
            })
    }
    private fun render() {
        val b = bound ?: return
        b.applicationsStatus.text = when {
            failed -> getString(R.string.server_access_failed)
            busy -> getString(R.string.loading)
            rows.isEmpty() -> getString(R.string.server_access_empty)
            total != null -> getString(R.string.server_access_total, total)
            else -> getString(R.string.server_access_loaded, rows.size)
        }
        b.applicationsFilter.setText(when (status) { "APPROVED" -> R.string.server_access_approved; "REJECTED" -> R.string.server_access_rejected; else -> R.string.server_access_pending })
        b.applicationsFilter.isEnabled = !busy
        b.applicationsList.removeAllViews()
        rows.forEach { application ->
            val row = ServerManagementReorderItemBinding.inflate(layoutInflater, b.applicationsList, false)
            row.reorderTitle.text = application.user?.globalName ?: application.user?.username ?: application.userId.toString()
            row.reorderTitle.setOnClickListener { WidgetUserSheet.show(parentFragmentManager, application.userId, guildId = guildId) }
            row.reorderDescription.text = listOfNotNull(application.createdAt, application.formResponses?.joinToString("\n\n") { field ->
                val response = field.response
                val text = when {
                    response == null || response.isJsonNull -> getString(R.string.server_access_unavailable)
                    field.fieldType == "MULTIPLE_CHOICE" && response.isJsonPrimitive && response.asJsonPrimitive.isNumber -> field.choices?.getOrNull(response.asInt) ?: response.asString
                    response.isJsonPrimitive -> response.asString
                    else -> response.toString()
                }
                "${field.label.orEmpty()}\n$text"
            }, application.rejectionReason).joinToString("\n\n")
            val pending = application.applicationStatus in listOf("SUBMITTED", "PENDING")
            row.reorderUp.setText(R.string.server_access_approve); row.reorderDown.setText(R.string.server_access_reject)
            row.reorderUp.isVisible = pending; row.reorderDown.isVisible = pending
            row.reorderUp.isEnabled = !busy; row.reorderDown.isEnabled = !busy; row.reorderRemove.isEnabled = !busy
            row.reorderUp.setOnClickListener { decision(application, "APPROVED") }; row.reorderDown.setOnClickListener { reject(application) }
            row.reorderRemove.setText(R.string.server_access_message); row.reorderRemove.setOnClickListener { message(application) }
            b.applicationsList.addView(row.root)
        }
        b.applicationsMore.isVisible = !exhausted || failed
        b.applicationsMore.isEnabled = !busy
        b.applicationsMore.setText(if (failed) R.string.retry else R.string.server_access_load_more)
    }
    override fun onPause() { busy = false; super.onPause() }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        private const val PAGE = 50
        private const val GUILD = "GUILD_ID"
        fun launch(context: Context, guildId: Long) = SettingsNavigation.launch(context, WidgetServerApplications::class.java, Intent().putExtra(GUILD, guildId))
    }
}
