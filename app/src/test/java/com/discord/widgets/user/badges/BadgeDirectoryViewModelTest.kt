package com.discord.widgets.user.badges

import com.discord.api.user.BadgeDirectoryResponse
import com.discord.api.user.BadgeVisibilitySettings
import com.discord.api.user.DirectoryBadge
import com.discord.restapi.RestAPIInterface
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import rx.Observable
import rx.android.plugins.RxAndroidPlugins
import rx.android.plugins.RxAndroidSchedulersHook
import rx.plugins.RxJavaHooks
import rx.schedulers.Schedulers
import rx.subjects.BehaviorSubject
import rx.subjects.PublishSubject

class BadgeDirectoryViewModelTest {
    @Before fun schedulers() {
        RxJavaHooks.setOnIOScheduler { Schedulers.immediate() }
        RxAndroidPlugins.getInstance().reset()
        RxAndroidPlugins.getInstance().registerSchedulersHook(object : RxAndroidSchedulersHook() {
            override fun getMainThreadScheduler() = Schedulers.immediate()
        })
    }
    @After fun reset() { RxJavaHooks.reset(); RxAndroidPlugins.getInstance().reset() }

    @Test fun `save merges the selected badge into fresh hidden settings and refreshes the profile`() {
        val f = Fixture()
        f.catalog = listOf(badge(18), badge(20, hidden = true), badge(99, hidden = true))
        f.model.setHidden(true)
        assertEquals(listOf(18, 20, 99), f.updates.single().hiddenBadges)
        assertEquals(2, f.catalogReads)
        assertTrue(f.model.requireViewState().detail!!.hidden)
        assertEquals(listOf(1L), f.profiles)
        assertTrue(f.tokens.all { it == TOKEN })
    }

    @Test fun `failed saves do not change the visible setting or refresh the profile`() {
        val f = Fixture()
        f.write = Observable.error(IllegalStateException("fixture rejection"))
        f.model.setHidden(true)
        assertTrue(f.model.requireViewState().error)
        assertFalse(f.model.requireViewState().saving)
        assertFalse(f.model.requireViewState().detail!!.hidden)
        assertTrue(f.profiles.isEmpty())
    }

    @Test fun `another user's directory cannot submit visibility changes`() {
        val f = Fixture(target = 2)
        f.model.setHidden(true)
        assertFalse(f.model.requireViewState().canManage)
        assertTrue(f.updates.isEmpty())
        assertEquals(1, f.catalogReads)
    }

    @Test fun `account changes cancel a pending save and ignore its completion`() {
        val f = Fixture()
        val pending = PublishSubject.create<Void>()
        f.write = pending
        f.model.setHidden(true)
        assertTrue(pending.hasObservers())
        f.auth.onNext("different-fixture-account")
        assertFalse(pending.hasObservers())
        pending.onCompleted()
        assertTrue(f.model.requireViewState().ended)
        assertNull(f.model.requireViewState().detail)
        assertTrue(f.profiles.isEmpty())
    }

    @Test fun `repeated taps cannot submit overlapping visibility changes`() {
        val f = Fixture()
        val pending = PublishSubject.create<Void>()
        f.write = pending
        f.model.setHidden(true)
        f.model.setHidden(false)
        assertEquals(1, f.updates.size)
        assertTrue(f.model.requireViewState().saving)
        pending.onCompleted()
        assertFalse(f.model.requireViewState().saving)
        assertTrue(f.model.requireViewState().detail!!.hidden)
    }

    @Test fun `protected and unearned badges cannot be changed while unknown owned badges are preserved`() {
        assertFalse(BadgeVisibilityPolicy.canHide(badge(1)))
        assertFalse(BadgeVisibilityPolicy.canHide(badge(22)))
        assertFalse(BadgeVisibilityPolicy.canHide(badge(18).copy(owned = false)))
        assertEquals(listOf(99), BadgeVisibilityPolicy.hiddenAfter(listOf(badge(18, true), badge(99, true)), 18, false))
        assertEquals(1, BadgeVisibilityPolicy.directoryId("premium_tenure_72_month_v2"))
        assertEquals(12, BadgeVisibilityPolicy.directoryId("guild_booster_lvl4"))
        assertEquals(18, BadgeVisibilityPolicy.directoryId("ACCOUNT_AGE"))
        assertNull(BadgeVisibilityPolicy.directoryId("future_badge"))
    }

    private class Fixture(target: Long = 1) {
        val auth = BehaviorSubject.create<String?>(TOKEN)
        var catalog = listOf(badge(18), badge(20))
        var catalogReads = 0
        var write: Observable<Void> = Observable.empty()
        val updates = mutableListOf<BadgeVisibilitySettings>()
        val tokens = mutableListOf<String>()
        val profiles = mutableListOf<Long>()
        private val api = Proxy.newProxyInstance(RestAPIInterface::class.java.classLoader, arrayOf(RestAPIInterface::class.java)) { _, method, args ->
            when (method.name) {
                "userBadgesGet" -> { catalogReads++; tokens += args[1] as String; Observable.just(BadgeDirectoryResponse(catalog)) }
                "userBadgeGet" -> { tokens += args[2] as String; Observable.just(badge(args[1] as Int)) }
                "userBadgeSettingsUpdate" -> { tokens += args[0] as String; updates += args[1] as BadgeVisibilitySettings; write }
                else -> throw AssertionError("Unexpected fixture call: ${method.name}")
            }
        } as RestAPIInterface
        val model = BadgeDirectoryViewModel(target, 18, api, 1, TOKEN, auth, true, profiles::add)
    }

    companion object {
        private const val TOKEN = "fixture-badge-auth"
        private fun badge(id: Int, hidden: Boolean = false) = DirectoryBadge(id, "fixture $id", owned = true, hidden = hidden)
    }
}
