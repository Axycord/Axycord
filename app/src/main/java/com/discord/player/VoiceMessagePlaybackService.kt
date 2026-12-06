package com.discord.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.discord.R
import com.discord.api.message.attachment.MessageAttachment
import com.discord.app.AppActivity
import com.discord.stores.StoreStream
import rx.Subscription
import rx.android.schedulers.AndroidSchedulers
import rx.subjects.BehaviorSubject

/** Process-wide UI state contains no views, contexts, credentials or attachment URLs. */
internal object VoiceMessagePlayback {
    val homeVisible = BehaviorSubject.create(false)
    var sourceChannelId: Long = 0L
        private set
    var sourceName: String = ""
        private set
    private val subject = BehaviorSubject.create(VoiceMessageSession.State())
    val states = subject.onBackpressureLatest().distinctUntilChanged()
    val state: VoiceMessageSession.State get() = subject.value
    fun publish(state: VoiceMessageSession.State) = subject.onNext(state)

    fun select(context: Context, attachment: MessageAttachment, speed: Float, channelId: Long = 0L, authorName: String = "") {
        sourceChannelId = channelId
        sourceName = authorName
        val intent = Intent(context, VoiceMessagePlaybackService::class.java)
            .setAction(VoiceMessagePlaybackService.SELECT)
            .putExtra("id", attachment.id).putExtra("url", attachment.url)
            .putExtra("duration", ((attachment.durationSecs ?: 0.0) * 1000).toLong())
            .putExtra("speed", speed)
        start(context, intent)
    }

    fun command(context: Context, action: String, position: Long = 0, speed: Float = 1f) {
        if (state.attachmentId == 0L) return
        start(context, Intent(context, VoiceMessagePlaybackService::class.java).setAction(action)
            .putExtra("id", state.attachmentId).putExtra("position", position).putExtra("speed", speed))
    }

    private fun start(context: Context, intent: Intent) {
        try {
            ContextCompat.startForegroundService(context.applicationContext, intent)
        } catch (_: IllegalStateException) {
            Toast.makeText(context, R.string.error_occurred_try_again, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.error_occurred_try_again, Toast.LENGTH_SHORT).show()
        }
    }
}

/** An unexported, user-started media owner; no playback survives logout or account switching. */
class VoiceMessagePlaybackService : Service() {
    private val session = VoiceMessageSession()
    private lateinit var mediaSession: MediaSession
    private var stateSubscription: Subscription? = null
    private var authSubscription: Subscription? = null
    private val handler = Handler(Looper.getMainLooper())
    private val expirePaused = Runnable { session.stop() }
    private var started = false
    private var owner: com.discord.models.authentication.AuthState? = null
    private var notificationState: Triple<Long, Boolean, Boolean>? = null
    private var metadataDuration = -1L
    private var mediaState: VoiceMessageSession.State? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        mediaSession = MediaSession(this, "Axycord voice messages").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { if (!session.state.playing) session.toggle() }
                override fun onPause() { if (session.state.playing) session.toggle() }
                override fun onStop() = session.stop()
                override fun onSeekTo(pos: Long) = seekPlayback(pos)
            })
            setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, getString(R.string.axycord_voice_message)).build())
            isActive = true
        }
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.axycord_voice_message), NotificationManager.IMPORTANCE_LOW))
        }
        // Foreground first: modern Android permits audio focus only for a visible app or FGS.
        startForeground(NOTIFICATION_ID, notification(session.state))
        stateSubscription = session.states.subscribe(::renderState)
        owner = StoreStream.getAuthentication().getAuthState()
        authSubscription = StoreStream.getAuthentication().observeAuthState()
            .observeOn(AndroidSchedulers.mainThread()).subscribe { auth ->
                if (auth == null || auth != owner) session.stop().also { stopSelf() }
            }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (owner == null || StoreStream.getAuthentication().getAuthState() != owner) {
            session.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != SELECT && intent?.getLongExtra("id", 0) != session.state.attachmentId) return START_NOT_STICKY
        when (intent?.action) {
            SELECT -> {
                val id = intent.getLongExtra("id", 0)
                val url = intent.getStringExtra("url")
                if (id == 0L || url?.startsWith("https://") != true) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                started = true
                if (session.state.attachmentId == id) session.toggle() else {
                    try {
                        val player = AppMediaPlayer.create(applicationContext, positionPollIntervalMs = 50)
                        val speed = intent.getFloatExtra("speed", 1f).takeIf { it.isFinite() && it in 0.75f..2f } ?: 1f
                        session.select(id, player, intent.getLongExtra("duration", 0), speed)
                        player.configureBackgroundAudio()
                        player.playAudio(MediaSource.create(MediaType.VIDEO, url, "VoiceMessage"))
                    } catch (_: Exception) {
                        session.stop(failed = true)
                    }
                }
            }
            TOGGLE -> session.toggle()
            SEEK -> seekPlayback(intent.getLongExtra("position", 0))
            SPEED -> session.setSpeed(intent.getFloatExtra("speed", 1f))
            STOP -> session.stop()
            else -> stopSelf()
        }
        if (session.state.attachmentId == 0L) stopSelf()
        return START_NOT_STICKY
    }

    private fun renderState(state: VoiceMessageSession.State) {
        VoiceMessagePlayback.publish(state)
        if (state.attachmentId == 0L) {
            if (state.failed) Toast.makeText(this, R.string.error_occurred_try_again, Toast.LENGTH_SHORT).show()
            if (started) stopSelf()
            return
        }
        val mediaKey = state.copy(positionMs = 0)
        if (mediaState != mediaKey) {
            mediaState = mediaKey
            updateMediaState(state)
        }
        if (metadataDuration != state.durationMs) {
            metadataDuration = state.durationMs
            mediaSession.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, getString(R.string.axycord_voice_message))
                .putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs).build())
        }
        val next = Triple(state.attachmentId, state.playing, state.buffering)
        if (notificationState != next) {
            notificationState = next
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(state))
            handler.removeCallbacks(expirePaused)
            if (!state.playing) handler.postDelayed(expirePaused, 120_000)
        }
    }

    private fun seekPlayback(position: Long) {
        session.seekTo(position)
        updateMediaState(session.state)
    }

    private fun updateMediaState(state: VoiceMessageSession.State) {
        mediaSession.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            .setState(when {
                !state.playing -> PlaybackState.STATE_PAUSED
                state.buffering -> PlaybackState.STATE_BUFFERING
                else -> PlaybackState.STATE_PLAYING
            }, state.positionMs, if (state.playing) state.speed else 0f).build())
    }

    private fun notification(state: VoiceMessageSession.State): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, AppActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val toggle = PendingIntent.getService(this, 1, Intent(this, javaClass).setAction(TOGGLE).putExtra("id", state.attachmentId), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 2, Intent(this, javaClass).setAction(STOP).putExtra("id", state.attachmentId), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder.setSmallIcon(R.drawable.ic_play_arrow_24dp)
            .setContentTitle(getString(R.string.axycord_voice_message))
            .setContentIntent(open).setDeleteIntent(stop).setOnlyAlertOnce(true).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(state.playing)
            .addAction(Notification.Action.Builder(if (state.playing) R.drawable.ic_pause_24dp else R.drawable.ic_play_arrow_24dp,
                getString(if (state.playing) R.string.pause else R.string.play), toggle).build())
            .addAction(Notification.Action.Builder(R.drawable.ic_close_24dp, getString(R.string.stop), stop).build())
            .setStyle(Notification.MediaStyle().setMediaSession(mediaSession.sessionToken).setShowActionsInCompactView(0, 1)).build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) { session.stop(); stopSelf() }

    override fun onDestroy() {
        authSubscription?.unsubscribe()
        stateSubscription?.unsubscribe()
        handler.removeCallbacks(expirePaused)
        session.stop()
        VoiceMessagePlayback.publish(VoiceMessageSession.State())
        mediaSession.release()
        @Suppress("DEPRECATION")
        stopForeground(true)
        super.onDestroy()
    }

    internal companion object {
        const val SELECT = "axycord.voice.SELECT"
        const val TOGGLE = "axycord.voice.TOGGLE"
        const val SEEK = "axycord.voice.SEEK"
        const val SPEED = "axycord.voice.SPEED"
        const val STOP = "axycord.voice.STOP"
        private const val CHANNEL = "voice_message_playback"
        private const val NOTIFICATION_ID = 12705
    }
}
