package com.discord.widgets.user.badges

import com.discord.api.user.BadgeDirectoryResponse
import com.discord.api.user.BadgeVisibilitySettings
import com.discord.api.user.DirectoryBadge
import com.discord.api.user.UserProfile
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

    @Test fun `own catalog uses me and merging preserves fresh hidden choices`() {
        val f = Fixture()
        val model = f.model()
        f.catalog = listOf(badge(18), badge(20, true), badge(99, true))
        model.setHidden(18, true)
        assertEquals(listOf(18, 20, 99), f.updates.single().hiddenBadges)
        assertEquals(listOf("@me", "@me"), f.paths)
        assertTrue(model.requireViewState().badges.all { it.hidden })
        assertEquals(listOf(1L), f.profiles)
        assertTrue(f.tokens.all { it == TOKEN })
    }

    @Test fun `save is optimistic and rejection rolls back without claiming synchronization`() {
        val f = Fixture(); val model = f.model()
        val pending = PublishSubject.create<Void>(); f.write = pending
        model.setHidden(18, true)
        assertTrue(model.requireViewState().badges.single { it.badgeId == 18 }.hidden)
        assertTrue(model.requireViewState().saving)
        model.setHidden(18, false)
        assertEquals(1, f.updates.size)
        pending.onError(IllegalStateException("fixture rejection"))
        assertEquals(BadgeDirectoryViewModel.Failure.SAVE, model.requireViewState().failure)
        assertFalse(model.requireViewState().badges.single { it.badgeId == 18 }.hidden)
        assertFalse(model.requireViewState().saving)
        assertTrue(f.profiles.isEmpty())
    }

    @Test fun `another profile only returns publicly visible earned badges and cannot edit`() {
        val f = Fixture(); f.catalog = listOf(badge(18), badge(20, true), badge(99).copy(owned = false))
        val model = f.model(target = 2)
        assertEquals(listOf(18), model.requireViewState().badges.map { it.badgeId })
        model.setHidden(18, true); model.reorder(listOf(18))
        assertFalse(model.requireViewState().canManage)
        assertTrue(f.updates.isEmpty())
        assertEquals(listOf("2"), f.paths)
    }

    @Test fun `account change cancels pending write clears private data and ignores late completion`() {
        val f = Fixture(); val model = f.model()
        val pending = PublishSubject.create<Void>(); f.write = pending
        model.setHidden(18, true)
        assertTrue(pending.hasObservers())
        f.auth.onNext("other-fixture-session")
        assertFalse(pending.hasObservers())
        pending.onCompleted()
        assertTrue(model.requireViewState().ended)
        assertTrue(model.requireViewState().badges.isEmpty())
        assertTrue(model.requireViewState().fallbackBadges.isEmpty())
        assertTrue(f.profiles.isEmpty())
    }

    @Test fun `order and hidden collection survive a new model while account snapshots stay separate`() {
        val f = Fixture(); f.catalog = listOf(badge(1), badge(18), badge(20), badge(99, true))
        val model = f.model()
        model.reorder(listOf(20, 1, 18))
        assertEquals(listOf(20, 1, 18), f.updates.single().displayOrder)
        assertNull(f.updates.single().hiddenBadges)
        val restarted = f.model()
        assertEquals(listOf(20, 1, 18, 99), restarted.requireViewState().badges.map { it.badgeId })
        assertTrue(restarted.requireViewState().badges.last().hidden)
        restarted.setHidden(99, false)
        assertEquals(listOf(20, 1, 18, 99), f.updates.last().displayOrder)
        assertTrue(f.updates.last().hiddenBadges!!.isEmpty())
        val other = Fixture(); other.catalog = listOf(badge(14))
        assertEquals(listOf(14), other.model(owner = 3, target = 3).requireViewState().badges.map { it.badgeId })
        assertEquals(listOf(20, 1, 18, 99), restarted.requireViewState().badges.map { it.badgeId })
    }

    @Test fun `nitro can move cannot hide and non subscribers cannot submit order`() {
        val f = Fixture(); f.catalog = listOf(badge(1), badge(18), badge(22))
        val model = f.model(nitro = false)
        model.setHidden(1, true); model.setHidden(22, true); model.reorder(listOf(18, 1))
        assertTrue(f.updates.isEmpty())
        model.setHidden(18, true)
        assertNull(f.updates.single().displayOrder)
        assertTrue(BadgeVisibilityPolicy.canMove(badge(1)))
        assertFalse(BadgeVisibilityPolicy.canHide(badge(1)))
    }

    @Test fun `resume is cached and explicit retry can recover a failed load`() {
        val f = Fixture(); val model = f.model()
        model.refresh(); assertEquals(1, f.paths.size)
        model.refresh(force = true); assertEquals(2, f.paths.size)
        f.clock += 60_001; model.refresh(); assertEquals(3, f.paths.size)
        f.readError = true; model.refresh(force = true)
        assertEquals(BadgeDirectoryViewModel.Failure.LOAD, model.requireViewState().failure)
        model.refresh(); assertEquals(4, f.paths.size)
        f.readError = false; model.refresh(force = true)
        assertNull(model.requireViewState().failure)
    }

    @Test fun `missing target never falls back to authenticated collection`() {
        val f = Fixture(); val model = f.model(target = 0)
        assertTrue(model.requireViewState().ended)
        assertTrue(f.paths.isEmpty())
    }

    @Test fun `details load directly using explicit owner and reject mismatched metadata`() {
        val f = Fixture()
        f.readError = true // A broken collection must not break individual details.
        val own = f.details(1, 18)
        assertEquals(18, own.requireViewState().badge!!.badgeId)
        assertEquals(listOf("@me/18"), f.detailPaths)
        assertTrue(f.paths.isEmpty())
        f.details(2, 20)
        assertEquals("2/20", f.detailPaths.last())
        f.detail = badge(99)
        assertTrue(f.details(2, 18).requireViewState().unavailable)
        f.detail = badge(18, hidden = true)
        assertTrue(f.details(2, 18).requireViewState().unavailable)
        f.detail = badge(18).copy(owned = false)
        assertTrue(f.details(2, 18).requireViewState().unavailable)
        val pending = PublishSubject.create<DirectoryBadge>(); f.detailResponse = pending
        val model = f.details(2, 18)
        f.auth.onNext(null)
        assertFalse(pending.hasObservers())
        pending.onNext(badge(18))
        assertTrue(model.requireViewState().ended)
        assertNull(model.requireViewState().badge)
    }

    @Test fun `profile emissions cannot replace target identity or expose viewer badges`() {
        val f = Fixture(); val model = f.model(target = 2)
        val gson = com.google.gson.Gson()
        f.profileEvents.onNext(gson.fromJson("""{"user":{"id":"1","username":"viewer"},"badges":[{"id":"viewer_only","description":"Viewer badge","icon":"viewer"}]}""", UserProfile::class.java))
        assertNull(model.requireViewState().userName)
        assertTrue(model.requireViewState().fallbackBadges.isEmpty())
        f.profileEvents.onNext(gson.fromJson("""{"user":{"id":"2","username":"target"},"badges":[{"id":"target_badge","description":"Target badge","icon":"target"}]}""", UserProfile::class.java))
        assertEquals("target", model.requireViewState().userName)
        assertEquals(listOf("target_badge"), model.requireViewState().fallbackBadges.map { it.badgeId })
        assertEquals(2L, model.requireViewState().fallbackBadges.single().ownerId)
        f.auth.onNext(null)
        assertFalse(f.profileEvents.hasObservers())
        assertTrue(model.requireViewState().fallbackBadges.isEmpty())
    }

    @Test fun `restored routes require same account and same login session`() {
        val hash = BadgeSession.fingerprint(TOKEN)
        assertTrue(BadgeSession.matches(1, hash, 1, TOKEN))
        assertFalse(BadgeSession.matches(1, hash, 2, TOKEN))
        assertFalse(BadgeSession.matches(1, hash, 1, "relogin"))
        assertFalse(BadgeSession.matches(1, hash, 1, null))
    }

    private class Fixture {
        val auth = BehaviorSubject.create<String?>(TOKEN)
        val profileEvents = PublishSubject.create<UserProfile>()
        var catalog = listOf(badge(18), badge(20))
        var write: Observable<Void>? = null
        var readError = false
        var clock = 0L
        var detail: DirectoryBadge? = null
        var detailResponse: Observable<DirectoryBadge>? = null
        val updates = mutableListOf<BadgeVisibilitySettings>()
        val paths = mutableListOf<String>()
        val detailPaths = mutableListOf<String>()
        val tokens = mutableListOf<String>()
        val profiles = mutableListOf<Long>()
        private val api = Proxy.newProxyInstance(RestAPIInterface::class.java.classLoader, arrayOf(RestAPIInterface::class.java)) { _, method, args ->
            when (method.name) {
                "userBadgesGet" -> {
                    paths += args[0] as String; tokens += args[1] as String
                    if (readError) Observable.error<BadgeDirectoryResponse>(IllegalStateException("fixture load"))
                    else Observable.just(BadgeDirectoryResponse(catalog))
                }
                "userBadgeGet" -> {
                    detailPaths += "${args[0]}/${args[1]}"; tokens += args[2] as String
                    detailResponse ?: Observable.just(detail ?: badge(args[1] as Int))
                }
                "userBadgeSettingsUpdate" -> {
                    tokens += args[0] as String
                    val patch = args[1] as BadgeVisibilitySettings; updates += patch
                    write ?: Observable.empty<Void>().doOnCompleted { catalog = BadgeVisibilityPolicy.apply(catalog, patch) }
                }
                else -> throw AssertionError("Unexpected fixture call: ${method.name}")
            }
        } as RestAPIInterface
        fun model(target: Long = 1, owner: Long = 1, nitro: Boolean = true) = BadgeDirectoryViewModel(
            userId = target, api = api, ownerId = owner, authorization = TOKEN, authorizationChanges = auth,
            discordBackend = true, hasNitro = nitro, profileChanges = profileEvents,
            ensureProfile = {}, profileChanged = { profiles += it }, now = { clock })
        fun details(target: Long, id: Int) = BadgeDetailsViewModel(target, id, api, 1, TOKEN, auth, true)
    }

    companion object {
        private const val TOKEN = "fixture-badge-auth"
        private fun badge(id: Int, hidden: Boolean = false) = DirectoryBadge(id, "fixture $id", owned = true, hidden = hidden)
    }
}
