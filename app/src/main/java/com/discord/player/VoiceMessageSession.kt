package com.discord.player

import rx.Observable
import rx.subjects.BehaviorSubject
import rx.subscriptions.CompositeSubscription

/** Owned by the playback service. UI subscribers never own or release its player. */
internal class VoiceMessageSession {
    data class State(
        val attachmentId: Long = 0,
        val playing: Boolean = false,
        val buffering: Boolean = false,
        val positionMs: Long = 0,
        val durationMs: Long = 0,
        val speed: Float = 1f,
        val failed: Boolean = false,
    )

    var state = State()
        private set
    private val subject = BehaviorSubject.create(state)
    val states: Observable<State> = subject.distinctUntilChanged()
    private var player: AppMediaPlayer? = null
    private var subscriptions = CompositeSubscription()

    fun select(attachmentId: Long, player: AppMediaPlayer, durationMs: Long, speed: Float) {
        releasePlayer()
        this.player = player
        publish(State(attachmentId, playing = true, buffering = true, durationMs = durationMs.coerceAtLeast(0), speed = speed))
        player.setPlaybackSpeed(speed)
        subscriptions.add(player.events.subscribe { event ->
            when (event) {
                AppMediaPlayer.Event.Ready -> publish(state.copy(playing = player.isPlaybackRequested(), buffering = false,
                    durationMs = player.durationMs().takeIf { it > 0 } ?: state.durationMs))
                AppMediaPlayer.Event.Buffering -> publish(state.copy(buffering = true))
                AppMediaPlayer.Event.Playing, AppMediaPlayer.Event.Paused ->
                    publish(state.copy(playing = player.isPlaybackRequested()))
                AppMediaPlayer.Event.Ended -> stop()
                is AppMediaPlayer.Event.CurrentPositionUpdate -> publish(state.copy(positionMs = event.positionMs))
            }
        })
        subscriptions.add(player.errors.subscribe { stop(failed = true) })
    }

    fun toggle() {
        val current = player ?: return
        if (state.playing) current.pause() else current.resume()
        publish(state.copy(playing = current.isPlaybackRequested()))
    }

    fun seekTo(positionMs: Long) {
        if (player == null) return
        val position = positionMs.coerceIn(0, state.durationMs)
        player?.seekTo(position)
        publish(state.copy(positionMs = position))
    }

    fun setSpeed(speed: Float) {
        if (player == null || !speed.isFinite() || speed !in 0.75f..2f) return
        player?.setPlaybackSpeed(speed)
        publish(state.copy(speed = speed))
    }

    fun stop(failed: Boolean = false) {
        releasePlayer()
        publish(State(failed = failed))
    }

    private fun releasePlayer() {
        subscriptions.unsubscribe()
        subscriptions = CompositeSubscription()
        player?.release()
        player = null
    }

    private fun publish(value: State) {
        state = value
        subject.onNext(value)
    }
}
