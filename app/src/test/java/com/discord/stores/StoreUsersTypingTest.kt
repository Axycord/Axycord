package com.discord.stores

import com.discord.api.user.TypingUser
import java.util.PriorityQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import rx.schedulers.TestScheduler

class StoreUsersTypingTest {
    @Test
    fun typingTimersRestartAndSnapshotsStayDetached() {
        val dispatchScheduler = TestScheduler()
        val dispatcher = Dispatcher(dispatchScheduler)
        val deck = com.discord.stores.updates.ObservationDeck()
        val timer = FakeTypingScheduler()
        val store = StoreUsersTyping(dispatcher, deck, { 1L }, timer)
        dispatcher.registerDispatchHandlers(StoreV2DispatchHandler(listOf(store), deck))
        val channelSnapshots = mutableListOf<Set<Long>>()
        val multiSnapshots = mutableListOf<Map<Long, Set<Long>>>()
        store.observeTypingUsers(10).subscribe(channelSnapshots::add)
        store.observeTypingUsersForChannels(setOf(10, 20)).subscribe(multiSnapshots::add)

        dispatcher.schedule {
            store.handleTypingStart(typing(10, 1))
            store.handleTypingStart(typing(10, 2))
        }
        dispatchScheduler.triggerActions()
        val detached = channelSnapshots.last()

        timer.advanceBy(5_000)
        dispatcher.schedule {
            store.handleTypingStart(typing(10, 2))
            store.handleTypingStart(typing(20, 3))
        }
        dispatchScheduler.triggerActions()
        assertEquals(setOf(2L), detached)
        assertEquals(mapOf(10L to setOf(2L), 20L to setOf(3L)), multiSnapshots.last())

        timer.advanceBy(5_000)
        dispatchScheduler.triggerActions()
        assertEquals(setOf(2L), channelSnapshots.last())

        dispatcher.schedule { store.handleMessageCreate(10, 2) }
        dispatchScheduler.triggerActions()
        assertEquals(emptySet<Long>(), channelSnapshots.last())

        timer.advanceBy(5_000)
        dispatchScheduler.triggerActions()
        assertEquals(emptyMap<Long, Set<Long>>(), multiSnapshots.last())

        dispatcher.schedule {
            store.handleTypingStart(typing(10, 4))
            store.reset()
        }
        dispatchScheduler.triggerActions()
        assertEquals(emptyMap<Long, Set<Long>>(), multiSnapshots.last())
    }

    @Test fun styleUpdatesWithoutChangingIdsAndCannotLeakBetweenChannelsOrAfterExpiry() {
        val scheduler = TestScheduler()
        val dispatcher = Dispatcher(scheduler)
        val deck = com.discord.stores.updates.ObservationDeck()
        val timer = FakeTypingScheduler()
        val store = StoreUsersTyping(dispatcher, deck, { 1L }, timer)
        dispatcher.registerDispatchHandlers(StoreV2DispatchHandler(listOf(store), deck))
        val snapshots = mutableListOf<Map<Long, com.discord.api.user.TypingIndicatorStyle?>>()
        store.observeTypingEntries(10).subscribe(snapshots::add)
        val first = com.discord.api.user.TypingIndicatorStyle(typingSuggestion = 1)
        val second = com.discord.api.user.TypingIndicatorStyle(typingSuggestion = 6)
        dispatcher.schedule { store.handleTypingStart(typing(10, 2).copy(typingIndicatorStyle = first)) }
        scheduler.triggerActions()
        assertEquals(first.normalized(), snapshots.last()[2L])
        dispatcher.schedule {
            store.handleTypingStart(typing(10, 2).copy(typingIndicatorStyle = second))
            store.handleTypingStart(typing(20, 2).copy(typingIndicatorStyle = first))
        }
        scheduler.triggerActions()
        assertEquals(second.normalized(), snapshots.last()[2L])
        dispatcher.schedule { store.handleTypingStart(typing(10, 2)) }
        scheduler.triggerActions()
        assertEquals(mapOf(2L to null), snapshots.last())
        timer.advanceBy(10_000)
        scheduler.triggerActions()
        assertEquals(emptyMap<Long, com.discord.api.user.TypingIndicatorStyle?>(), snapshots.last())
        dispatcher.schedule { store.handleTypingStart(typing(10, 1).copy(typingIndicatorStyle = first)) }
        scheduler.triggerActions()
        assertTrue(snapshots.last().isEmpty())
    }

    private fun typing(channelId: Long, userId: Long) = TypingUser(userId, 0, channelId, null)

    private class FakeTypingScheduler : TypingScheduler {
        private data class Task(
            val at: Long,
            val order: Long,
            val action: () -> Unit,
            var cancelled: Boolean = false,
        )

        private val tasks = PriorityQueue(compareBy<Task>({ it.at }, { it.order }))
        private var now = 0L
        private var order = 0L

        override fun schedule(delayMs: Long, action: () -> Unit): TypingCancellable {
            val task = Task(now + delayMs, order++, action)
            tasks += task
            return TypingCancellable { task.cancelled = true }
        }

        fun advanceBy(milliseconds: Long) {
            val target = now + milliseconds
            while (tasks.isNotEmpty() && tasks.peek().at <= target) {
                val task = tasks.remove()
                now = task.at
                if (!task.cancelled) task.action()
            }
            now = target
        }
    }
}
