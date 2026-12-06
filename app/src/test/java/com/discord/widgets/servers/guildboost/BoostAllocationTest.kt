package com.discord.widgets.servers.guildboost

import com.discord.api.guild.boost.*
import org.junit.Assert.*
import org.junit.Test

class BoostAllocationTest {
    private fun listing(id: Long, price: Int?, dependency: Long? = null, category: String = "level") =
        BoostListing("Item", null, BoostSku(id, dependency, BoostMetadata(price, null, null, null)),
            BoostListingMetadata(category, null, null, null, null))
    @Test fun `server supplied incremental prices accumulate through dependencies`() {
        val catalogue = listOf(listing(1, 4), listing(2, 6, 1), listing(3, 9, 2)).associateBy { it.sku!!.id }
        assertEquals(19, BoostAllocation.cost(3, catalogue))
        assertEquals(listOf(1L, 2L, 3L), BoostAllocation.levels(catalogue).map { it.sku!!.id })
    }
    @Test fun `missing prices missing dependencies and cycles do not permit spend estimates`() {
        assertNull(BoostAllocation.cost(1, mapOf(1L to listing(1, null))))
        assertNull(BoostAllocation.cost(1, mapOf(1L to listing(1, 3, 99))))
        assertNull(BoostAllocation.cost(1, mapOf(1L to listing(1, 3, 2), 2L to listing(2, 5, 1))))
    }
    @Test fun `ledger counts each active perk once and rejects unrecognized entitlements`() {
        val catalogue = listOf(listing(1, 4), listing(2, 6, 1), listing(3, 3, category = "perk")).associateBy { it.sku!!.id }
        val guild = BoostGuildSnapshot(2, 20, emptyList(), null)
        val perk = BoostEntitlement(100, 3, 101, false, null, null, null)
        assertEquals(13, BoostAllocation.spent(guild, catalogue, listOf(perk, perk.copy(id = 102))))
        assertNull(BoostAllocation.spent(guild, catalogue, listOf(perk.copy(skuId = 99))))
    }
}
