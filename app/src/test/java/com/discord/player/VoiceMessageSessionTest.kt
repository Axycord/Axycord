package com.discord.player

import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.upstream.DataSource
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import rx.android.plugins.RxAndroidPlugins
import rx.android.plugins.RxAndroidSchedulersHook
import rx.schedulers.Schedulers
import rx.schedulers.TestScheduler

class VoiceMessageSessionTest {
    @Before fun schedulers() {
        RxAndroidPlugins.getInstance().reset()
        RxAndroidPlugins.getInstance().registerSchedulersHook(object : RxAndroidSchedulersHook() {
            override fun getMainThreadScheduler() = Schedulers.immediate()
        })
    }
    @After fun reset() = RxAndroidPlugins.getInstance().reset()

    @Test fun `detaching all row subscribers preserves playback and restores controls to a new row`() {
        val engine = Engine()
        val session = VoiceMessageSession()
        val row = session.states.subscribe()
        session.select(42, engine.player, 4000, 1.5f)
        engine.listener.onPlaybackStateChanged(Player.STATE_READY)
        engine.listener.onIsPlayingChanged(true)
        engine.position = 1500
        engine.clock.advanceTimeBy(50, TimeUnit.MILLISECONDS)
        row.unsubscribe()
        assertEquals(0, engine.releases)
        assertEquals(1500L, session.state.positionMs)
        val restored = mutableListOf<VoiceMessageSession.State>()
        val nextRow = session.states.subscribe(restored::add)
        assertEquals(42L, restored.single().attachmentId)
        assertEquals(1.5f, restored.single().speed, 0f)
        session.toggle()
        assertFalse(restored.last().playing)
        session.toggle()
        assertTrue(restored.last().playing)
        nextRow.unsubscribe()
        session.stop()
        assertEquals(1, engine.releases)
        assertEquals(0L, session.state.attachmentId)
    }

    @Test fun `selecting another note releases the previous player and ignores its late events`() {
        val first = Engine()
        val second = Engine()
        val session = VoiceMessageSession()
        session.select(42, first.player, 4000, 1f)
        session.select(43, second.player, 4000, 1f)
        first.listener.onPlaybackStateChanged(Player.STATE_ENDED)
        assertEquals(1, first.releases)
        assertEquals(0, second.releases)
        assertEquals(43L, session.state.attachmentId)
        session.stop()
        session.stop()
        assertEquals(1, second.releases)
    }

    @Test fun `seek speed and completion remain owned by the same note`() {
        val engine = Engine()
        val session = VoiceMessageSession()
        session.select(42, engine.player, 4000, 1f)
        session.seekTo(9000)
        assertEquals(4000L, engine.position)
        session.seekTo(-10)
        assertEquals(0L, engine.position)
        session.setSpeed(2f)
        session.setSpeed(Float.NaN)
        session.setSpeed(5f)
        assertEquals(2f, engine.speed, 0f)
        engine.listener.onPlaybackStateChanged(Player.STATE_ENDED)
        assertEquals(1, engine.releases)
        assertEquals(0L, session.state.attachmentId)
        assertFalse(session.state.failed)
    }

    @Test fun `decoder errors release the player and report a failed stopped session`() {
        val engine = Engine()
        val session = VoiceMessageSession()
        session.select(42, engine.player, 4000, 1f)
        engine.listener.onPlayerError(PlaybackException("fixture", null, PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertEquals(1, engine.releases)
        assertTrue(session.state.failed)
        assertEquals(0L, session.state.attachmentId)
    }

    private class Engine {
        val listener = RxPlayerEventListener()
        val clock = TestScheduler()
        var releases = 0
        var position = 0L
        var requested = true
        var speed = 1f
        private val exo = Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { _, method, args ->
            when (method.name) {
                "getVolume" -> 1f
                "getDuration" -> 4000L
                "getCurrentPosition" -> position
                "getPlayWhenReady" -> requested
                "setPlayWhenReady" -> { requested = args[0] as Boolean; null }
                "pause" -> { requested = false; listener.onIsPlayingChanged(false); null }
                "play" -> { requested = true; listener.onIsPlayingChanged(true); null }
                "seekTo" -> { position = args.last() as Long; null }
                "setPlaybackSpeed" -> { speed = args[0] as Float; null }
                "release" -> { releases++; null }
                else -> null
            }
        } as ExoPlayer
        val player = AppMediaPlayer(exo, listener, DataSource.Factory { throw AssertionError("No network in fixture") },
            timerScheduler = clock, positionPollIntervalMs = 50)
    }
}
