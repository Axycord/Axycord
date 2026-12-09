package com.discord.widgets.servers.guildboost

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import com.discord.R
import com.discord.app.AppFragment
import com.discord.app.AppScreenRouter
import com.discord.models.guild.Guild
import com.discord.stores.StoreStream
import com.discord.utilities.icon.IconUtils
import com.discord.utilities.rx.appSubscribe
import com.discord.utilities.rx.ui
import com.discord.views.VitoImageView
import com.discord.widgets.settings.guildboost.WidgetSettingsGuildBoost
import kotlin.math.roundToInt

class WidgetGuildBoost : AppFragment(R.layout.axycord_widget_guild_boost_status) {
    private val guildId by lazy { mostRecentIntent.getLongExtra(INTENT_EXTRA_GUILD_ID, -1L) }
    private lateinit var content: View
    private lateinit var unavailable: View
    private lateinit var name: TextView
    private lateinit var icon: VitoImageView
    private lateinit var boostCount: TextView
    private lateinit var boostLevel: TextView
    private lateinit var progress: ProgressBar
    private lateinit var perkCards: List<GuildBoostPerkView>

    override fun onViewBound(view: View) {
        super.onViewBound(view)
        setActionBarTitle(R.string.axycord_boosts_status_title)
        setActionBarDisplayHomeAsUpEnabled(true)
        content = view.findViewById(R.id.axycord_boosts_status_content)
        unavailable = view.findViewById(R.id.axycord_boosts_status_unavailable)
        name = view.findViewById(R.id.axycord_boosts_status_guild)
        icon = view.findViewById(R.id.axycord_boosts_status_icon)
        boostCount = view.findViewById(R.id.axycord_boosts_status_count)
        boostLevel = view.findViewById(R.id.axycord_boosts_status_level)
        progress = view.findViewById(R.id.axycord_boosts_status_progress)
        perkCards = listOf(
            view.findViewById(R.id.axycord_boosts_perks_level_one),
            view.findViewById(R.id.axycord_boosts_perks_level_two),
            view.findViewById(R.id.axycord_boosts_perks_level_three),
        )
        view.findViewById<View>(R.id.axycord_boosts_status_cta).setOnClickListener {
            WidgetSettingsGuildBoost.launch(it.context, guildId)
        }
    }

    override fun onViewBoundOrOnResume() {
        super.onViewBoundOrOnResume()
        if (guildId <= 0L) {
            activity?.finish()
            return
        }
        StoreStream.getGuilds().observeGuild(guildId).ui(this)
            .appSubscribe(javaClass, onNext = ::render)
    }

    private fun render(guild: Guild?) {
        content.visibility = if (guild != null) View.VISIBLE else View.GONE
        unavailable.visibility = if (guild == null) View.VISIBLE else View.GONE
        if (guild == null) return

        name.text = guild.name
        IconUtils.setIcon(icon, guild)
        val tier = guild.premiumTier.coerceIn(0, BOOST_THRESHOLDS.size)
        val boosts = guild.premiumSubscriptionCount.coerceAtLeast(0)
        boostCount.text = resources.getQuantityString(R.plurals.axycord_boosts_total, boosts, boosts)
        boostLevel.text = getString(R.string.axycord_boosts_status_level, tier, BOOST_THRESHOLDS.size)
        // Guild totals can include allocations for separate perks. Only the guild's actual
        // tier tells us how many level milestones have been unlocked.
        progress.max = BOOST_THRESHOLDS.size
        progress.progress = tier
        progress.contentDescription = boostLevel.text
        perkCards.forEachIndexed { index, card -> card.configure(index + 1, tier, guild.id) }
    }

    companion object {
        private const val INTENT_EXTRA_GUILD_ID = "GUILD_ID"

        fun create(context: Context, guildId: Long) = AppScreenRouter.launch(
            context,
            WidgetGuildBoost::class.java,
            Intent().putExtra(INTENT_EXTRA_GUILD_ID, guildId),
        )

        internal val BOOST_THRESHOLDS = intArrayOf(2, 7, 14)

        internal fun totalProgress(tier: Int, boosts: Int, thresholds: IntArray): Int {
            if (tier >= 3) return 100
            val current = if (tier == 0) 0 else thresholds[tier - 1]
            return (((boosts - current).toFloat() / (thresholds[tier] - current) * 33.3f) + tier * 33.3f)
                .roundToInt().coerceIn(0, 100)
        }
    }
}
