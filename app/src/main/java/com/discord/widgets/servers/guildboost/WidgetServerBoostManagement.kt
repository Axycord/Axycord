package com.discord.widgets.servers.guildboost

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.discord.R
import com.discord.api.guild.boost.*
import com.discord.api.permission.Permission
import com.discord.app.AppFragment
import com.discord.databinding.ServerManagementReorderItemBinding
import com.discord.databinding.WidgetServerBoostManagementBinding
import com.discord.stores.StoreGuildBoost
import com.discord.stores.StoreStream
import com.discord.utilities.icon.IconUtils
import com.discord.utilities.permissions.PermissionUtils
import com.discord.utilities.rest.RestAPI
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.restSubscribeOn
import com.discord.utilities.rx.ui
import com.discord.utilities.time.ClockFactory
import com.discord.utilities.time.TimeUtils
import com.discord.utilities.uri.UriHandler
import com.discord.widgets.notice.WidgetNoticeDialog
import com.discord.widgets.servers.WidgetServerSettingsRoles
import com.discord.widgets.servers.WidgetServerSettingsServerTag
import com.discord.widgets.settings.SettingsNavigation
import com.discord.widgets.settings.guildboost.WidgetSettingsGuildBoost
import com.discord.widgets.user.usersheet.WidgetUserSheet
import rx.Observable

/** Member-visible server ledger; allocation actions require elevated administrator access. */
class WidgetServerBoostManagement : AppFragment(R.layout.widget_server_boost_management) {
    private val guildId get() = mostRecentIntent.getLongExtra(GUILD, 0L)
    private var bound: WidgetServerBoostManagementBinding? = null
    private var accountId = 0L
    private var loading = false
    private var busy = false
    private var data: Data? = null
    private var visibleHistory = 25
    private data class Data(val guild: BoostGuildSnapshot?, val catalogue: List<BoostListing>?, val entitlements: List<BoostEntitlement>?, val history: List<ServerBoostSubscription>?)
    private fun member() = StoreStream.getUsers().getMe().id == accountId && StoreStream.getGuilds().getGuild(guildId) != null
    private fun canAllocate(): Boolean {
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return false
        val me = StoreStream.getUsers().getMe()
        return member() && PermissionUtils.canAndIsElevated(Permission.ADMINISTRATOR,
            StoreStream.getPermissions().getGuildPermissions()[guildId], me.mfaEnabled, guild.mfaLevel)
    }
    override fun onViewBound(view: View) {
        super.onViewBound(view)
        bound = WidgetServerBoostManagementBinding.bind(view)
        accountId = StoreStream.getUsers().getMe().id
        setActionBarTitle(R.string.server_boost_management); setActionBarDisplayHomeAsUpEnabled()
        bound?.boostManagementReload?.setOnClickListener { load() }
        bound?.boostManagementApply?.setOnClickListener { if (member()) WidgetGuildBoost.create(it.context, guildId) }
        bound?.boostManagementMySlots?.setOnClickListener { WidgetSettingsGuildBoost.launch(it.context) }
        bound?.boostManagementLearn?.setOnClickListener { UriHandler.handle(it.context, FAQ) }
        bound?.boostManagementMore?.setOnClickListener { visibleHistory += 25; render() }
    }
    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        StoreStream.getUsers().observeMeId().ui(this).appSubscribe(javaClass) { if (it != accountId) appActivity?.onBackPressed() }
        StoreStream.getGuildBoost().observeGuildBoostState().ui(this).appSubscribe(javaClass) { slots ->
            val available = (slots as? StoreGuildBoost.State.Loaded)?.boostSlotMap?.values?.count {
                !it.canceled && it.premiumGuildSubscription == null && it.cooldownExpiresAtTimestamp <= ClockFactory.get().currentTimeMillis()
            }
            bound?.boostManagementMySlots?.text = available?.let { getString(R.string.server_boost_slots, it) } ?: getString(R.string.server_boost_slots_unavailable)
        }
        StoreStream.getGuildBoost().fetchUserGuildBoostState()
        load()
    }
    private fun fetch(): Observable<Data> = Observable.zip(
        RestAPI.api.getGuildBoostManagementSnapshot(guildId).map { it as BoostGuildSnapshot? }.onErrorReturn { null },
        RestAPI.api.getGuildBoostCatalogue(guildId).map { it as List<BoostListing>? }.onErrorReturn { null },
        RestAPI.api.getGuildBoostEntitlements(guildId).map { it as List<BoostEntitlement>? }.onErrorReturn { null },
        RestAPI.api.getServerBoostSubscriptions(guildId).map { it as List<ServerBoostSubscription>? }.onErrorReturn { null }, ::Data)
    private fun load() {
        if (!member() || loading || busy) return
        loading = true; render()
        fetch().restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, onTerminated = { loading = false; render() }, onNext = {
            if (member()) data = it
        })
    }
    private fun active(source: Data) = source.entitlements?.filter {
        it.deleted != true && (it.endsAt == null || TimeUtils.parseUTCDate(it.endsAt) > ClockFactory.get().currentTimeMillis())
    }
    private fun catalogue(source: Data) = source.catalogue.orEmpty().mapNotNull { item -> item.sku?.id?.let { it to item } }.toMap()
    private fun spent(source: Data): Int? {
        val guild = source.guild ?: return null
        if (source.catalogue == null) return null
        return BoostAllocation.spent(guild, catalogue(source), active(source) ?: return null)
    }
    private fun supported(item: BoostListing): Boolean {
        if (item.powerupMetadata?.categoryType == "level") return true
        val features = item.sku?.powerupMetadata?.guildFeatures?.features ?: return false
        return features.isNotEmpty() && features.all { it == "GUILD_TAGS" || it == "ENHANCED_ROLE_COLORS" || it.startsWith("GUILD_TAGS_BADGE_PACK_") || it == "VANITY_URL" || it == "MAX_FILE_SIZE_250_MB" }
    }
    private fun unlocked(source: Data, item: BoostListing): Boolean {
        if (item.powerupMetadata?.categoryType == "level") {
            val index = BoostAllocation.levels(catalogue(source)).indexOfFirst { it.sku?.id == item.sku?.id }
            return index >= 0 && index < (source.guild?.premiumTier ?: 0)
        }
        return active(source)?.any { it.skuId == item.sku?.id } == true
    }
    private fun canToggle(source: Data, item: BoostListing, enable: Boolean): Boolean {
        val price = item.sku?.powerupMetadata?.boostPrice?.takeIf { it >= 0 } ?: return false
        val spent = spent(source) ?: return false
        val total = source.guild?.premiumSubscriptionCount ?: return false
        if (!supported(item) || !canAllocate() || total < spent) return false
        val index = BoostAllocation.levels(catalogue(source)).indexOfFirst { it.sku?.id == item.sku?.id }
        val tier = source.guild?.premiumTier ?: return false
        if (item.powerupMetadata?.categoryType == "level") {
            if (source.guild.features?.contains("PREMIUM_TIER_3_OVERRIDE") == true) return false
            return if (enable) index == tier && total - spent >= price else index == tier - 1
        }
        val dependency = item.sku.dependentSkuId
        val dependencyReady = dependency == null || active(source)?.any { it.skuId == dependency } == true ||
            BoostAllocation.levels(catalogue(source)).take(tier).any { it.sku?.id == dependency }
        if (!enable) {
            val days = item.powerupMetadata?.deactivationCooldownPeriodDays ?: 0
            if (days > 0) {
                val startsAt = active(source)?.firstOrNull { it.skuId == item.sku?.id }?.startsAt ?: return false
                val timestamp = TimeUtils.parseUTCDate(startsAt)
                if (timestamp <= 0 || ClockFactory.get().currentTimeMillis() < timestamp + days.toLong() * 86_400_000L) return false
            }
        }
        return if (enable) !unlocked(source, item) && dependencyReady && total - spent >= price else unlocked(source, item)
    }
    private fun toggle(item: BoostListing, enable: Boolean) {
        val source = data ?: return
        if (busy || !canToggle(source, item, enable)) return
        val sku = item.sku ?: return
        val title = item.summary.orEmpty()
        WidgetNoticeDialog.show(parentFragmentManager, headerText = title,
            bodyText = if (enable) getString(R.string.server_boost_confirm_enable, sku.powerupMetadata?.boostPrice, title) + (item.powerupMetadata?.deactivationCooldownPeriodDays?.takeIf { it > 0 }?.let { "\n" + getString(R.string.server_boost_cooldown, it) } ?: "") else getString(R.string.server_boost_confirm_disable, title),
            okText = getString(if (enable) R.string.server_boost_enable else R.string.server_boost_disable), cancelText = getString(R.string.cancel),
            listenerMap = mapOf(R.id.notice_ok to {
                if (canAllocate() && !busy) {
                    busy = true; render()
                    fetch().flatMap { current ->
                        val latest = current.catalogue?.firstOrNull { it.sku?.id == sku.id }
                        check(latest != null && latest.sku?.powerupMetadata?.boostPrice == sku.powerupMetadata?.boostPrice &&
                            latest.sku?.dependentSkuId == sku.dependentSkuId && latest.powerupMetadata?.deactivationCooldownPeriodDays == item.powerupMetadata?.deactivationCooldownPeriodDays &&
                            canToggle(current, latest, enable)) { getString(R.string.server_boost_failed) }
                        if (enable) RestAPI.api.activateGuildBoostPerk(guildId, sku.id) else RestAPI.api.deactivateGuildBoostPerk(guildId, sku.id)
                    }.restSubscribeOn(retry = false).ui(this).appSubscribe(javaClass, context = context,
                        onTerminated = { busy = false; load() }, onNext = {})
                }
            }))
    }
    private fun render() {
        val b = bound ?: return
        val source = data
        val guild = StoreStream.getGuilds().getGuild(guildId) ?: return
        setActionBarSubtitle(guild.name)
        b.boostManagementStatus.isVisible = loading || source == null || source.catalogue.isNullOrEmpty() || source.entitlements == null || source.guild == null
        b.boostManagementStatus.setText(if (loading) R.string.loading else R.string.server_boost_failed)
        b.boostManagementReload.isEnabled = !loading && !busy
        val spent = source?.let(::spent)
        val total = source?.guild?.premiumSubscriptionCount
        b.boostManagementSummary.text = if (total != null && spent != null && total >= spent) getString(R.string.server_boost_summary, total - spent, spent, total)
            else getString(R.string.server_boost_total_only, total ?: guild.premiumSubscriptionCount)
        b.boostManagementLevels.removeAllViews(); b.boostManagementPerks.removeAllViews()
        if (source != null) {
            val catalogue = catalogue(source)
            val levels = BoostAllocation.levels(catalogue)
            val currentBase = levels.getOrNull((source.guild?.premiumTier ?: 0) - 1)?.sku?.id?.let { BoostAllocation.cost(it, catalogue) }
            val levelPoints = if (total != null && spent != null && currentBase != null) (total - spent + currentBase).coerceAtLeast(0) else total
            (levels + source.catalogue.orEmpty().filter { it.powerupMetadata?.categoryType == "perk" }).forEach { item ->
                val level = item.powerupMetadata?.categoryType == "level"
                val parent = if (level) b.boostManagementLevels else b.boostManagementPerks
                val row = ServerManagementReorderItemBinding.inflate(layoutInflater, parent, false)
                row.reorderTitle.text = item.summary
                val price = item.sku?.powerupMetadata?.boostPrice
                val enabled = unlocked(source, item)
                val cumulative = item.sku?.id?.let { BoostAllocation.cost(it, catalogue) }
                val benefits = item.sku?.powerupMetadata?.guildFeatures
                row.reorderDescription.text = listOfNotNull(item.description,
                    getString(if (enabled) R.string.server_boost_enabled else R.string.server_boost_locked),
                    price?.let { getString(R.string.server_boost_cost, it) },
                    item.powerupMetadata?.deactivationCooldownPeriodDays?.takeIf { it > 0 }?.let { getString(R.string.server_boost_cooldown, it) },
                    if (level && cumulative != null && total != null) getString(R.string.server_boost_progress, (levelPoints ?: 0).coerceAtMost(cumulative), cumulative) else null,
                    benefits?.additionalEmojiSlots?.let { getString(R.string.server_boost_slots_emoji, it) },
                    benefits?.additionalStickerSlots?.let { getString(R.string.server_boost_slots_sticker, it) },
                    benefits?.additionalSoundSlots?.let { getString(R.string.server_boost_slots_sound, it) },
                    benefits?.features?.joinToString(" · "),
                    if (!supported(item)) getString(R.string.server_boost_setup_unavailable) else null).joinToString("\n")
                val image = item.powerupMetadata?.staticImageUrl ?: item.sku?.powerupMetadata?.staticImageUrl
                row.reorderImage.isVisible = image != null; IconUtils.setIcon(row.reorderImage, image)
                row.reorderUp.setText(R.string.server_boost_enable); row.reorderDown.setText(R.string.server_boost_disable)
                row.reorderUp.isEnabled = !busy && canToggle(source, item, true); row.reorderDown.isEnabled = !busy && canToggle(source, item, false)
                row.reorderUp.setOnClickListener { toggle(item, true) }; row.reorderDown.setOnClickListener { toggle(item, false) }
                row.reorderRemove.isVisible = false
                val features = benefits?.features.orEmpty()
                row.reorderTitle.setOnClickListener {
                    if (canAllocate() && enabled) when {
                        features.any { it == "GUILD_TAGS" || it.startsWith("GUILD_TAGS_BADGE_PACK_") } -> WidgetServerSettingsServerTag.launch(requireContext(), guildId)
                        "ENHANCED_ROLE_COLORS" in features -> WidgetServerSettingsRoles.launch(requireContext(), guildId)
                    }
                }
                parent.addView(row.root)
            }
        }
        b.boostManagementHistory.removeAllViews()
        val history = source?.history?.filter { it.guildId == guildId }?.sortedByDescending { it.id }
        b.boostManagementHistoryStatus.isVisible = history.isNullOrEmpty()
        b.boostManagementHistoryStatus.setText(if (history == null) R.string.server_boost_history_unavailable else R.string.server_boost_history_empty)
        history.orEmpty().take(visibleHistory).forEach { subscription ->
            val row = ServerManagementReorderItemBinding.inflate(layoutInflater, b.boostManagementHistory, false)
            row.reorderTitle.text = subscription.user?.globalName ?: subscription.user?.username ?: subscription.userId.toString()
            row.reorderDescription.text = listOfNotNull(getString(if (subscription.ended == true) R.string.server_boost_history_ended else R.string.server_boost_history_active),
                getString(R.string.server_boost_history_created, TimeUtils.toUTCDateTime(TimeUtils.parseSnowflake(subscription.id))),
                subscription.endsAt?.let { getString(R.string.server_boost_history_ends, it) }).joinToString("\n")
            row.reorderUp.isVisible = false; row.reorderDown.isVisible = false; row.reorderRemove.isVisible = false
            row.reorderTitle.setOnClickListener { WidgetUserSheet.show(parentFragmentManager, subscription.userId, guildId = guildId) }
            b.boostManagementHistory.addView(row.root)
        }
        b.boostManagementMore.isVisible = history != null && visibleHistory < history.size
    }
    override fun onPause() { loading = false; busy = false; super.onPause() }
    override fun onDestroyView() { bound = null; super.onDestroyView() }
    companion object {
        private const val GUILD = "GUILD_ID"
        private const val FAQ = "https://support.discord.com/hc/en-us/articles/360028038352-Server-Boosting-FAQ"
        fun launch(context: Context, guildId: Long) = SettingsNavigation.launch(context, WidgetServerBoostManagement::class.java, Intent().putExtra(GUILD, guildId))
    }
}
