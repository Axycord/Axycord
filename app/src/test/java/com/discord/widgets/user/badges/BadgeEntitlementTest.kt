package com.discord.widgets.user.badges

import android.app.Application
import com.discord.api.premium.PremiumTier
import com.discord.stores.Dispatcher
import com.discord.stores.StoreUser
import com.discord.stores.StoreV2DispatchHandler
import com.discord.stores.updates.ObservationDeck
import com.discord.utilities.cache.SharedPreferencesProvider
import com.discord.utilities.developer.DeveloperSettings
import com.discord.utilities.persister.Persister
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.discord.utilities.user.UserUtils.isPremium
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import rx.Observable
import rx.schedulers.TestScheduler

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class BadgeEntitlementTest {
    @Test fun `developer premium display cannot grant server badge reordering entitlement`() {
        SharedPreferencesProvider.init(RuntimeEnvironment.getApplication())
        Persister.init(Files.createTempDirectory("badge-entitlement").toFile(), Observable.never())
        val scheduler = TestScheduler()
        val deck = ObservationDeck()
        val dispatcher = Dispatcher(scheduler)
        val cache = Persister("badge-account", StoreUser.EMPTY_ME_USER)
        cache.set(StoreUser.EMPTY_ME_USER.copy(id = 42, premiumTier = PremiumTier.NONE))
        val store = StoreUser(dispatcher, deck, cache)
        dispatcher.registerDispatchHandlers(StoreV2DispatchHandler(listOf(store), deck))
        try {
            DeveloperSettings.setPremiumTierOverride(PremiumTier.TIER_2)
            dispatcher.schedule { store.restore() }
            scheduler.triggerActions()
            assertEquals(PremiumTier.TIER_2, store.getMe().premiumTier)
            assertEquals(PremiumTier.NONE, store.getMeWithoutDeveloperOverrides().premiumTier)
            assertEquals(42L, store.getMeWithoutDeveloperOverrides().id)
            assertTrue(store.getMe().isPremium)
            assertFalse(store.getMeWithoutDeveloperOverrides().isPremium)
            dispatcher.schedule {
                cache.set(cache.get().copy(premiumTier = PremiumTier.PREMIUM_GUILD_SUBSCRIPTION_ONLY))
                store.restore()
            }
            scheduler.triggerActions()
            assertFalse(store.getMeWithoutDeveloperOverrides().isPremium)
            dispatcher.schedule { store.reset() }
            scheduler.triggerActions()
            assertEquals(0L, store.getMeWithoutDeveloperOverrides().id)
        } finally {
            DeveloperSettings.setPremiumTierOverride(null)
        }
    }
}
