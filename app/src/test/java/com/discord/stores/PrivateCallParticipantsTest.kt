package com.discord.stores

import com.discord.api.channel.Channel
import com.discord.models.user.CoreUser
import com.discord.models.user.User
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import org.junit.Assert.*
import org.junit.Test
import rx.Observable
import rx.subjects.BehaviorSubject

class PrivateCallParticipantsTest {
    @Test fun `id-only dm resolves connected participants and refreshes late user avatars`() {
        val users = BehaviorSubject.create<Map<Long, User>>(emptyMap())
        val seen = mutableListOf<Collection<User>>()
        var requested = emptyList<Long>()
        val subscription = StoreVoiceParticipants.observePrivateCallUsers(channel(), listOf(1, 42, 43), 1) { ids ->
            requested = ids.toList()
            users
        }.subscribe(seen::add)
        assertEquals(listOf(42L, 43L), requested)
        assertTrue(seen.last().isEmpty())
        users.onNext(mapOf(42L to CoreUser(42, "peer", avatar = "first"), 43L to CoreUser(43, "connected")))
        assertEquals(listOf(42L, 43L), seen.last().map(User::id))
        assertEquals("first", seen.last().first().avatar)
        users.onNext(mapOf(42L to CoreUser(42, "renamed", avatar = "updated"), 43L to CoreUser(43, "connected")))
        assertEquals("updated", seen.last().first().avatar)
        assertEquals("renamed", seen.last().first().username)
        subscription.unsubscribe()
        assertFalse(users.hasObservers())
    }

    @Test fun `group recipients retain fallback users while fresh cache wins and self is not duplicated`() {
        val channel = channel().copy(type = Channel.GROUP_DM, recipientIds = listOf(1, 42, 42, 43), recipients = listOf(
            com.discord.api.user.User(42, "old peer"), com.discord.api.user.User(43, "fallback"),
        ))
        val users = StoreVoiceParticipants.observePrivateCallUsers(channel, listOf(1, 42), 1) {
            Observable.just(mapOf<Long, User>(42L to CoreUser(42, "fresh peer")))
        }.toBlocking().first().toList()
        assertEquals(listOf(42L, 43L), users.map(User::id))
        assertEquals(listOf("fresh peer", "fallback"), users.map(User::username))
    }

    private fun channel(): Channel = GsonBuilder()
        .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()
        .fromJson("""{"id":"20","type":1,"recipient_ids":["42"]}""", Channel::class.java)
}
