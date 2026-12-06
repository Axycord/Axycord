package com.discord.models.guild

import com.discord.utilities.persister.CachedFormat
import com.discord.api.emoji.GuildEmoji
import com.discord.api.guild.GuildExplicitContentFilter
import com.discord.api.guild.GuildFeature
import com.discord.api.guild.GuildHubType
import com.discord.api.guild.GuildTagProfile
import com.discord.api.guild.GuildMaxVideoChannelUsers
import com.discord.api.guild.GuildIncidentsData
import com.discord.api.guild.GuildNsfwLevel
import com.discord.api.guild.GuildVerificationLevel
import com.discord.api.guild.welcome.GuildWelcomeScreen
import com.discord.api.role.GuildRole
import com.discord.api.sticker.Sticker
import com.discord.api.guild.Guild as ApiGuild

@CachedFormat
data class Guild(
    val roles: List<GuildRole> = emptyList(),
    val emojis: List<GuildEmoji> = emptyList(),
    val stickers: List<Sticker> = emptyList(),
    val name: String = "",
    val description: String? = null,
    val defaultMessageNotifications: Int = 0,
    val id: Long = 0L,
    val region: String? = null,
    val ownerId: Long = 0L,
    val icon: String? = null,
    val verificationLevel: GuildVerificationLevel = GuildVerificationLevel.NONE,
    val explicitContentFilter: GuildExplicitContentFilter = GuildExplicitContentFilter.NONE,
    val unavailable: Boolean = false,
    val mfaLevel: Int = 0,
    val afkTimeout: Int = 0,
    val afkChannelId: Long? = null,
    val systemChannelId: Long? = null,
    val features: Set<GuildFeature> = emptySet(),
    val memberCount: Int = 0,
    val banner: String? = null,
    val splash: String? = null,
    val premiumTier: Int = 0,
    val premiumSubscriptionCount: Int = 0,
    val systemChannelFlags: Int = 0,
    val joinedAt: String? = null,
    val rulesChannelId: Long? = null,
    val publicUpdatesChannelId: Long? = null,
    val preferredLocale: String? = null,
    val welcomeScreen: GuildWelcomeScreen? = null,
    val maxVideoChannelUsers: GuildMaxVideoChannelUsers = GuildMaxVideoChannelUsers.Unlimited,
    val vanityUrlCode: String? = null,
    val approximatePresenceCount: Int = 0,
    val nsfw: Boolean = false,
    val hubType: GuildHubType? = null,
    val safetyAlertsChannelId: Long? = null,
    val premiumProgressBarEnabled: Boolean = false,
    val nsfwLevel: GuildNsfwLevel = GuildNsfwLevel.DEFAULT,
    val ownerConfiguredContentLevel: GuildNsfwLevel? = null,
    val incidentsData: GuildIncidentsData? = null,
    val officialMessageColor: Int? = null,
    /** The guild's server tag, when it has one. */
    val profile: GuildTagProfile? = null,
    val homeHeader: String? = null,
) {
    val shortName: String = toShortName(name)

    fun hasIcon() = !icon.isNullOrEmpty()

    companion object {
        private val POSSESSIVE_S = Regex("'s ")
        private val WORD_TAIL = Regex("(\\w)(\\w*)")
        private val WHITESPACE = Regex("\\s")

        /** Initials shown in place of an icon, also used by rows that have no full guild record. */
        fun toShortName(name: String): String = name.replace(POSSESSIVE_S, " ")
            .replace(WORD_TAIL, "$1")
            .replace(WHITESPACE, "")

        /**
         * A record built from a payload that is not a guild the user is in.
         *
         * The membership-screening screens and the pending-applications folder both have to render
         * a guild the client has never received a `GUILD_CREATE` for, from whatever partial shape
         * carried it — the verification form's `guild`, or `GET /users/@me/join-request-guilds`.
         * Every absent field falls back to the [Guild] default rather than to a previous record,
         * because there is no previous record.
         */
        fun fromPartial(api: ApiGuild): Guild = Guild().merge(api)
    }
    fun hasFeature(feature: GuildFeature) = feature in features
    fun isOwner(userId: Long) = ownerId == userId
    fun isHub() = hasFeature(GuildFeature.HUB)
    fun canHaveAnimatedBanner() = hasFeature(GuildFeature.ANIMATED_BANNER)

    /*
     * Boosting is tierless: a guild unlocks a perk by having powerups applied to it, and the server
     * reports the result in `features`. `premiumTier` is now only the level shown on progress bars
     * and badges, so deriving entitlement from it grants perks the guild has not actually unlocked.
     */

    fun canHaveBanner() = hasFeature(GuildFeature.BANNER)
    fun canHaveSplash() = hasFeature(GuildFeature.INVITE_SPLASH)

    /** A guild that lost the perk keeps a vanity it already set, but can no longer edit it. */
    fun canHaveVanityURL() =
        hasFeature(GuildFeature.VANITY_URL) ||
            (hasFeature(GuildFeature.GUILD_WEB_PAGE_VANITY_URL) && !vanityUrlCode.isNullOrEmpty())
}

/**
 * Folds a wire guild onto the record already held for it.
 *
 * Lives here rather than on the store because partial guilds reach the client from places that are
 * not the guild stream — the membership-screening form and the join-request guild list both carry
 * one for a guild the user has not joined.
 */
fun Guild.merge(api: ApiGuild): Guild {
    fun <T> field(name: String, current: T, incoming: T): T =
        if (api.receivedFields?.contains(name) == false) current else incoming
    fun <T> nullable(name: String, current: T?, incoming: T?): T? = when (api.receivedFields?.contains(name)) {
        true -> incoming
        false -> current
        null -> incoming ?: current
    }
    // Gson bypasses Kotlin constructors; omitted fields in partial guild payloads are JVM null.
    val incomingName: String? = api.name
    val incomingFeatures: List<GuildFeature>? = api.features
    val incomingNsfwLevel: GuildNsfwLevel? = api.nsfwLevel
    return Guild(
        roles = emptyList(),
        emojis = api.emojis ?: emojis,
        stickers = api.stickers ?: stickers,
        name = incomingName?.takeIf(String::isNotEmpty) ?: name,
        description = nullable("description", description, api.description),
        defaultMessageNotifications = api.defaultMessageNotifications ?: defaultMessageNotifications,
        id = api.id.takeUnless { it == 0L } ?: id,
        region = nullable("region", region, api.region),
        ownerId = api.ownerId.takeUnless { it == 0L } ?: ownerId,
        icon = nullable("icon", icon, api.icon),
        verificationLevel = api.verificationLevel ?: verificationLevel,
        explicitContentFilter = api.explicitContentFilter ?: explicitContentFilter,
        unavailable = field("unavailable", unavailable, api.unavailable),
        mfaLevel = field("mfa_level", mfaLevel, api.mfaLevel),
        afkTimeout = api.afkTimeout.takeUnless { it == 0 } ?: afkTimeout,
        afkChannelId = if (api.receivedFields == null) api.afkChannelId else nullable("afk_channel_id", afkChannelId, api.afkChannelId),
        systemChannelId = if (api.receivedFields == null) api.systemChannelId else nullable("system_channel_id", systemChannelId, api.systemChannelId),
        features = incomingFeatures?.filterNotNull()?.toSet() ?: features,
        memberCount = field("member_count", memberCount, api.memberCount),
        banner = if (api.receivedFields == null) api.banner else nullable("banner", banner, api.banner),
        splash = nullable("splash", splash, api.splash),
        premiumTier = field("premium_tier", premiumTier, api.premiumTier),
        premiumSubscriptionCount = field("premium_subscription_count", premiumSubscriptionCount, api.premiumSubscriptionCount),
        systemChannelFlags = field("system_channel_flags", systemChannelFlags, api.systemChannelFlags),
        joinedAt = api.joinedAt ?: joinedAt,
        rulesChannelId = nullable("rules_channel_id", rulesChannelId, api.rulesChannelId),
        publicUpdatesChannelId = nullable("public_updates_channel_id", publicUpdatesChannelId, api.publicUpdatesChannelId),
        preferredLocale = api.preferredLocale ?: preferredLocale,
        welcomeScreen = nullable("welcome_screen", welcomeScreen, api.welcomeScreen),
        profile = nullable("profile", profile, api.profile),
        homeHeader = nullable("home_header", homeHeader, api.homeHeader),
        maxVideoChannelUsers = api.maxVideoChannelUsers ?: maxVideoChannelUsers,
        vanityUrlCode = nullable("vanity_url_code", vanityUrlCode, api.vanityUrlCode),
        approximatePresenceCount = api.approximatePresenceCount.takeUnless { it == 0 } ?: approximatePresenceCount,
        nsfw = field("nsfw", nsfw, api.nsfw),
        hubType = if (api.receivedFields == null) api.hubType else nullable("hub_type", hubType, api.hubType),
        safetyAlertsChannelId = if (api.receivedFields == null) api.safetyAlertsChannelId else nullable("safety_alerts_channel_id", safetyAlertsChannelId, api.safetyAlertsChannelId),
        premiumProgressBarEnabled = field("premium_progress_bar_enabled", premiumProgressBarEnabled, api.premiumProgressBarEnabled),
        nsfwLevel = incomingNsfwLevel ?: nsfwLevel,
        ownerConfiguredContentLevel = if (api.receivedFields == null) api.ownerConfiguredContentLevel else nullable("owner_configured_content_level", ownerConfiguredContentLevel, api.ownerConfiguredContentLevel),
        incidentsData = nullable("incidents_data", incidentsData, api.incidentsData),
        officialMessageColor = nullable("official_message_color", officialMessageColor, api.officialMessageColor),
    )
}
