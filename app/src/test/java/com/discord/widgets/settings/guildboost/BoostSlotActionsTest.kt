package com.discord.widgets.settings.guildboost

import org.junit.Assert.assertEquals
import org.junit.Test

class BoostSlotActionsTest {
    @Test
    fun availableSlotCanBeAppliedWithoutBillingMetadata() {
        assertEquals(
            WidgetSettingsGuildBoostSubscriptionAdapter.SlotActions(true, false, false, false),
            WidgetSettingsGuildBoostSubscriptionAdapter.slotActions(false, false, false, false, false),
        )
    }

    @Test
    fun appliedSlotCanTransferOnlyOutsideCooldown() {
        for (cooldown in listOf(false, true)) {
            assertEquals(
                WidgetSettingsGuildBoostSubscriptionAdapter.SlotActions(false, !cooldown, true, false),
                WidgetSettingsGuildBoostSubscriptionAdapter.slotActions(true, cooldown, false, true, false),
            )
        }
    }

    @Test
    fun canceledSlotCanOnlyResumeWhenAllowed() {
        for (canResume in listOf(false, true)) {
            assertEquals(
                WidgetSettingsGuildBoostSubscriptionAdapter.SlotActions(false, false, false, canResume),
                WidgetSettingsGuildBoostSubscriptionAdapter.slotActions(false, false, true, true, canResume),
            )
        }
    }
}
