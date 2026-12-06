package com.discord.api.guild.boost

import com.discord.api.user.User

/** Official published-listing catalogue; costs and dependencies are server supplied. */
data class BoostListing(val summary: String?, val description: String?, val sku: BoostSku?, val powerupMetadata: BoostListingMetadata?)
data class BoostListingMetadata(val categoryType: String?, val animatedImageUrl: String?, val staticImageUrl: String?,
    val storeRemovalDate: String?, val deactivationCooldownPeriodDays: Int?)
data class BoostSku(val id: Long, val dependentSkuId: Long?, val powerupMetadata: BoostMetadata?)
data class BoostMetadata(val boostPrice: Int?, val guildFeatures: BoostFeatures?, val animatedImageUrl: String?, val staticImageUrl: String?)
data class BoostFeatures(val features: List<String>?, val additionalEmojiSlots: Int?, val additionalStickerSlots: Int?, val additionalSoundSlots: Int?)
data class BoostEntitlement(val id: Long, val skuId: Long, val guildId: Long?, val deleted: Boolean?, val endsAt: String?, val startsAt: String?, val sku: BoostSku?)
data class BoostGuildSnapshot(val premiumTier: Int?, val premiumSubscriptionCount: Int?, val features: List<String>?, val premiumFeatures: BoostFeatures?)
data class ServerBoostSubscription(val id: Long, val guildId: Long, val userId: Long, val ended: Boolean?, val endsAt: String?,
    val pauseEndsAt: String?, val user: User?)

object BoostAllocation {
    /** Dependency prices are incremental. Unknown nodes and cycles cannot produce a spend estimate. */
    fun cost(id: Long, catalogue: Map<Long, BoostListing>, visited: Set<Long> = emptySet()): Int? {
        if (id in visited) return null
        val sku = catalogue[id]?.sku ?: return null
        val own = sku.powerupMetadata?.boostPrice?.takeIf { it >= 0 } ?: return null
        val dependency = sku.dependentSkuId?.let { cost(it, catalogue, visited + id) ?: return null } ?: 0
        return (own.toLong() + dependency).takeIf { it <= Int.MAX_VALUE }?.toInt()
    }
    fun levels(catalogue: Map<Long, BoostListing>) = catalogue.values.filter { it.powerupMetadata?.categoryType == "level" }
        .sortedBy { it.sku?.id?.let { id -> cost(id, catalogue) } ?: Int.MAX_VALUE }
    fun spent(guild: BoostGuildSnapshot, catalogue: Map<Long, BoostListing>, active: List<BoostEntitlement>): Int? {
        val tier = guild.premiumTier ?: return null
        val level = if (guild.features?.contains("PREMIUM_TIER_3_OVERRIDE") == true || tier == 0) 0 else
            levels(catalogue).getOrNull(tier - 1)?.sku?.id?.let { cost(it, catalogue) } ?: return null
        val tierListing = levels(catalogue).getOrNull(tier - 1)
        val covered = mutableSetOf<String>()
        val walked = mutableSetOf<Long>()
        var current = tierListing?.sku?.id
        while (current != null && walked.add(current)) {
            val listing = catalogue[current] ?: return null
            covered.addAll(listing.sku?.powerupMetadata?.guildFeatures?.features.orEmpty())
            current = listing.sku?.dependentSkuId
        }
        var perks = 0L
        for (entitlement in active.distinctBy { it.skuId }) {
            val listing = catalogue[entitlement.skuId] ?: return null
            when (listing.powerupMetadata?.categoryType) {
                "level" -> Unit
                "perk" -> {
                    val granted = listing.sku?.powerupMetadata?.guildFeatures?.features.orEmpty()
                    val overrideFree = guild.features?.contains("PREMIUM_TIER_3_OVERRIDE") == true && granted.isNotEmpty() &&
                        granted.all { it == "GUILD_TAGS" || it == "ENHANCED_ROLE_COLORS" || it.startsWith("GUILD_TAGS_BADGE_PACK_") }
                    if (!overrideFree && !(granted.isNotEmpty() && covered.containsAll(granted)))
                        perks += listing.sku?.powerupMetadata?.boostPrice?.takeIf { it >= 0 } ?: return null
                }
                else -> return null
            }
        }
        return (level + perks).takeIf { it <= Int.MAX_VALUE }?.toInt()
    }
}
