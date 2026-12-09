package com.discord.widgets.settings.guildboost

import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.discord.R
import com.discord.i18n.I18nHooks
import com.discord.models.domain.ModelGuildBoostSlot
import com.discord.models.guild.Guild
import com.discord.utilities.icon.IconUtils
import com.discord.views.guildboost.GuildBoostProgressView
import com.discord.views.VitoImageView
import java.util.Date

class WidgetSettingsGuildBoostSubscriptionAdapter(
    @Suppress("UNUSED_PARAMETER") recycler: RecyclerView,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    sealed class Item(val type: Int, val key: String) {
        data class GuildItem(val guild: Guild?, val guildId: Long, val boostCount: Int) : Item(TYPE_GUILD, guildId.toString())
        data class GuildBoostItem(val boostSlot: ModelGuildBoostSlot, val boostEndsAt: String?) : Item(TYPE_GUILD_BOOST, boostSlot.id.toString())
        data class HeaderItem(val headerStringId: Int) : Item(TYPE_HEADER, headerStringId.toString())

        companion object {
            const val TYPE_GUILD = 0
            const val TYPE_GUILD_BOOST = 1
            const val TYPE_HEADER = 2
        }
    }

    private var items = emptyList<Item>()
    private var subscribe: (Long) -> Unit = {}
    private var transfer: (ModelGuildBoostSlot, Long) -> Unit = { _, _ -> }
    private var cancel: (Long, Boolean) -> Unit = { _, _ -> }
    private var canCancel = false
    private var canUncancel = false

    fun configure(
        guildBoostItems: List<Item>,
        subscribeListener: (Long) -> Unit,
        transferListener: (ModelGuildBoostSlot, Long) -> Unit,
        cancelListener: (Long, Boolean) -> Unit,
        canCancelBoosts: Boolean,
        canUncancelBoosts: Boolean,
    ) {
        items = guildBoostItems
        subscribe = subscribeListener
        transfer = transferListener
        cancel = cancelListener
        canCancel = canCancelBoosts
        canUncancel = canUncancelBoosts
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size
    override fun getItemViewType(position: Int) = items[position].type

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            Item.TYPE_GUILD -> GuildListItem(inflater.inflate(R.layout.axycord_view_boost_applied_guild, parent, false))
            Item.TYPE_GUILD_BOOST -> GuildBoostListItem(inflater.inflate(R.layout.axycord_view_boost_slot, parent, false))
            Item.TYPE_HEADER -> HeaderListItem(inflater.inflate(R.layout.axycord_view_boost_header, parent, false))
            else -> error("Invalid boost item type $viewType")
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = when (holder) {
        is GuildListItem -> holder.bind(items[position] as Item.GuildItem)
        is GuildBoostListItem -> holder.bind(items[position] as Item.GuildBoostItem)
        is HeaderListItem -> holder.bind(items[position] as Item.HeaderItem)
        else -> Unit
    }

    internal data class SlotActions(val apply: Boolean, val transfer: Boolean, val cancel: Boolean, val resume: Boolean) {
        val showMenu get() = transfer || cancel || resume
    }

    companion object {
        internal fun slotActions(applied: Boolean, coolingDown: Boolean, canceled: Boolean, canCancel: Boolean, canUncancel: Boolean) =
            SlotActions(!applied && !coolingDown && !canceled, applied && !coolingDown && !canceled, !canceled && canCancel, canceled && canUncancel)
    }

    inner class GuildBoostListItem(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val action: TextView = itemView.findViewById(R.id.boosted_boost_action)
        private val cancelled: View = itemView.findViewById(R.id.boosted_boost_cancelled)
        private val cooldown: TextView = itemView.findViewById(R.id.boosted_boost_cooldown)
        private val date: TextView = itemView.findViewById(R.id.boosted_boost_date)

        fun bind(item: Item.GuildBoostItem) {
            val slot = item.boostSlot
            val applied = slot.premiumGuildSubscription
            val coolingDown = slot.cooldownExpiresAtTimestamp > System.currentTimeMillis()
            cancelled.visibility = if (slot.canceled) View.VISIBLE else View.GONE
            date.text = applied?.id?.let { DateFormat.format("MMMM dd, yyyy", Date((it ushr 22) + 1420070400000L)) }
                ?: itemView.context.getString(R.string.premium_guild_subscription_unused_slot_description)
            cooldown.visibility = if (coolingDown) View.VISIBLE else View.GONE
            if (coolingDown) cooldown.text = itemView.context.getString(R.string.premium_guild_subscription_transfer_button_disabled_tooltip)
            val actions = slotActions(applied != null, coolingDown, slot.canceled, canCancel, canUncancel)
            action.visibility = if (actions.apply || actions.showMenu) View.VISIBLE else View.GONE
            action.setText(if (actions.apply) R.string.premium_guild_subscription_select_server_button else R.string.manage_premium_guild_subscription)
            action.setOnClickListener { source ->
                if (actions.apply) subscribe(slot.id) else if (actions.showMenu) showActions(source, item, actions)
            }
        }

        private fun showActions(source: View, item: Item.GuildBoostItem, actions: SlotActions) {
            val applied = item.boostSlot.premiumGuildSubscription
            PopupMenu(source.context, source).apply {
                if (actions.transfer && applied != null) menu.add(R.string.premium_guild_subscription_transfer_button).setOnMenuItemClickListener {
                    transfer(item.boostSlot, applied.guildId); true
                }
                if (actions.cancel) menu.add(R.string.cancel).setOnMenuItemClickListener {
                    cancel(item.boostSlot.id, true); true
                }
                if (actions.resume) menu.add(R.string.premium_guild_subscription_slot_uncancel_button_mobile).setOnMenuItemClickListener {
                    cancel(item.boostSlot.id, false); true
                }
                show()
            }
        }
    }

    class GuildListItem(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val count: TextView = itemView.findViewById(R.id.boosted_sample_guild_count)
        private val icon: VitoImageView = itemView.findViewById(R.id.boosted_sample_guild_icon)
        private val name: TextView = itemView.findViewById(R.id.boosted_sample_guild_name)
        private val progress: GuildBoostProgressView = itemView.findViewById(R.id.boosted_guild_progress_view)

        fun bind(item: Item.GuildItem) {
            val guild = item.guild
            icon.visibility = if (guild == null) View.GONE else View.VISIBLE
            if (guild != null) IconUtils.setIcon(icon, guild)
            name.text = guild?.name ?: itemView.context.getString(R.string.axycord_boosts_unknown_server)
            count.text = I18nHooks.plural(
                itemView.context,
                R.plurals.guild_settings_premium_guild_tier_requirement_required,
                item.boostCount,
            )
            progress.visibility = if (guild == null) View.GONE else View.VISIBLE
            if (guild != null) progress.configure(guild.id, guild.premiumTier, guild.premiumSubscriptionCount)
        }
    }

    class HeaderListItem(itemView: View) : RecyclerView.ViewHolder(itemView) {
        fun bind(item: Item.HeaderItem) { (itemView as TextView).setText(item.headerStringId) }
    }
}
