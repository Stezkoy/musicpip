package com.musicpip.testplayer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.musicpip.testplayer.R

object TestPlayerController {

    const val ACTION_PLAY_PAUSE = "com.musicpip.testplayer.action.PLAY_PAUSE"
    const val ACTION_PREVIOUS = "com.musicpip.testplayer.action.PREVIOUS"
    const val ACTION_NEXT = "com.musicpip.testplayer.action.NEXT"
    const val ACTION_LIKE = "com.musicpip.testplayer.action.LIKE"

    private const val CHANNEL_ID = "test_playback"
    private const val NOTIFICATION_ID = 42

    private data class Track(
        val title: String,
        val artist: String,
        val durationMs: Long,
        val colors: IntArray
    )

    private val tracks = listOf(
        Track(
            title = "Midnight Drive",
            artist = "Neon Waves",
            durationMs = 225_000L,
            colors = intArrayOf(
                0xFF4A148C.toInt(),
                0xFFE91E63.toInt(),
                0xFF00BCD4.toInt(),
                0xFFFF9800.toInt()
            )
        ),
        Track(
            title = "Sunset Boulevard",
            artist = "Test Artist",
            durationMs = 252_000L,
            colors = intArrayOf(
                0xFFFF5722.toInt(),
                0xFFFFC107.toInt(),
                0xFF9C27B0.toInt(),
                0xFF3F51B5.toInt()
            )
        )
    )

    private var initialized = false
    private lateinit var appContext: Context
    private lateinit var notificationManager: NotificationManager
    private var session: MediaSession? = null
    private var callback: (() -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private var trackIndex = 0
    private var playing = false
    private var positionMs = 0L
    private var liked = false
    private val artCache = HashMap<Int, Bitmap>()
    var delayArtwork = false
    private var artReady = true
    private var delayedArtRunnable: Runnable? = null

    private val timer = object : Runnable {
        override fun run() {
            if (initialized && playing) {
                positionMs += 1_000L
                val duration = currentTrack.durationMs
                if (positionMs >= duration) {
                    next()
                } else {
                    updateState()
                    updateNotification()
                    notifyUpdate()
                }
            }
            if (initialized) {
                handler.postDelayed(this, 1_000L)
            }
        }
    }

    private val mediaCallback = object : MediaSession.Callback() {
        override fun onPlay() {
            setPlaying(true)
        }

        override fun onPause() {
            setPlaying(false)
        }

        override fun onSkipToNext() {
            next()
        }

        override fun onSkipToPrevious() {
            previous()
        }

        override fun onCustomAction(action: String, extras: Bundle?) {
            if (action == ACTION_LIKE) {
                toggleLike()
            }
        }
    }

    val isPlaying: Boolean get() = playing
    val isLiked: Boolean get() = liked
    val currentTitle: String get() = currentTrack.title
    val currentArtist: String get() = currentTrack.artist
    val currentPositionMs: Long get() = positionMs
    val currentDurationMs: Long get() = currentTrack.durationMs
    val currentArtwork: Bitmap get() = artworkFor(trackIndex)

    fun init(context: Context, onUpdate: (() -> Unit)? = null) {
        appContext = context.applicationContext
        if (onUpdate != null) callback = onUpdate
        if (initialized) {
            notifyUpdate()
            return
        }
        initialized = true
        notificationManager =
            appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createChannel()
        createSession()
        updateMetadata()
        updateState()
        updateNotification()
        handler.postDelayed(timer, 1_000L)
        notifyUpdate()
    }

    fun setCallback(onUpdate: (() -> Unit)?) {
        callback = onUpdate
        notifyUpdate()
    }

    fun clearCallback() {
        callback = null
    }

    fun playPause() {
        if (!initialized) return
        setPlaying(!playing)
    }

    fun next() {
        if (!initialized) return
        trackIndex = (trackIndex + 1) % tracks.size
        positionMs = 0L
        applyMetadataForTrack()
        updateState()
        updateNotification()
        notifyUpdate()
    }

    fun previous() {
        if (!initialized) return
        trackIndex = (trackIndex - 1 + tracks.size) % tracks.size
        positionMs = 0L
        applyMetadataForTrack()
        updateState()
        updateNotification()
        notifyUpdate()
    }

    fun toggleLike() {
        if (!initialized) return
        liked = !liked
        cancelDelayedArt()
        artReady = true
        updateMetadata()
        updateNotification()
        notifyUpdate()
    }

    fun release() {
        if (!initialized) return
        initialized = false
        handler.removeCallbacks(timer)
        cancelDelayedArt()
        session?.isActive = false
        session?.release()
        session = null
        notificationManager.cancel(NOTIFICATION_ID)
        callback = null
    }

    private val currentTrack: Track
        get() = tracks[trackIndex]

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Test playback",
            NotificationManager.IMPORTANCE_LOW
        )
        notificationManager.createNotificationChannel(channel)
    }

    private fun createSession() {
        val newSession = MediaSession(appContext, "MusicPipTestPlayer")
        newSession.setCallback(mediaCallback, handler)
        newSession.setFlags(
            MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
        )
        newSession.setSessionActivity(contentPendingIntent())
        newSession.isActive = true
        session = newSession
    }

    private fun setPlaying(value: Boolean) {
        playing = value
        updateState()
        updateNotification()
        notifyUpdate()
    }

    private fun applyMetadataForTrack() {
        cancelDelayedArt()
        if (!delayArtwork) {
            artReady = true
            updateMetadata()
            return
        }
        artReady = false
        updateMetadata(includeArt = false)
        val runnable = Runnable {
            delayedArtRunnable = null
            artReady = true
            updateMetadata()
            updateNotification()
            notifyUpdate()
        }
        delayedArtRunnable = runnable
        handler.postDelayed(runnable, 1_000L)
    }

    private fun cancelDelayedArt() {
        delayedArtRunnable?.let { handler.removeCallbacks(it) }
        delayedArtRunnable = null
    }

    private fun updateMetadata(includeArt: Boolean = true) {
        val rating = Rating.newHeartRating(liked)
        val builder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, currentTrack.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, currentTrack.artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, "MusicPIP Test Album")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, currentTrack.durationMs)
            .putRating(MediaMetadata.METADATA_KEY_USER_RATING, rating)
            .putRating(MediaMetadata.METADATA_KEY_RATING, rating)
        if (includeArt) {
            val art = artworkFor(trackIndex)
            builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
            builder.putBitmap(MediaMetadata.METADATA_KEY_ART, art)
        }
        session?.setMetadata(builder.build())
    }

    private fun updateState() {
        val actions = PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS
        val state = PlaybackState.Builder()
            .setActions(actions)
            .addCustomAction(
                PlaybackState.CustomAction.Builder(
                    ACTION_LIKE,
                    "Like",
                    R.drawable.ic_heart
                ).build()
            )
            .setState(
                if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                positionMs,
                1f
            )
            .build()
        session?.setPlaybackState(state)
    }

    private fun updateNotification() {
        val notification = Notification.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(currentTrack.title)
            .setContentText(currentTrack.artist)
            .setLargeIcon(if (artReady) artworkFor(trackIndex) else null)
            .setContentIntent(contentPendingIntent())
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(playing)
            .setProgress(
                currentTrack.durationMs.toInt(),
                positionMs.toInt().coerceIn(0, currentTrack.durationMs.toInt()),
                false
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_previous,
                    "Previous",
                    broadcastPendingIntent(ACTION_PREVIOUS, 1)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (playing) "Pause" else "Play",
                    broadcastPendingIntent(ACTION_PLAY_PAUSE, 2)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_next,
                    "Next",
                    broadcastPendingIntent(ACTION_NEXT, 3)
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    R.drawable.ic_heart,
                    if (liked) "Unlike" else "Like",
                    broadcastPendingIntent(ACTION_LIKE, 4)
                ).build()
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    private fun contentPendingIntent(): PendingIntent {
        val intent = android.content.Intent(appContext, TestPlayerActivity::class.java)
        return PendingIntent.getActivity(
            appContext,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun broadcastPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = android.content.Intent(appContext, PlayerActionReceiver::class.java)
            .setAction(action)
        return PendingIntent.getBroadcast(
            appContext,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notifyUpdate() {
        callback?.invoke()
    }

    private fun artworkFor(index: Int): Bitmap {
        artCache[index]?.let { return it }
        val size = 512
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val track = tracks[index]
        paint.shader = LinearGradient(
            0f,
            0f,
            size.toFloat(),
            size.toFloat(),
            track.colors,
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

        paint.shader = RadialGradient(
            size / 2f,
            size / 2f,
            size * 0.46f,
            0x33000000,
            0x00000000,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = 0xDD101014.toInt()
        canvas.drawCircle(size / 2f, size / 2f, size * 0.31f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = 0x33FFFFFF
        for (step in 1..6) {
            canvas.drawCircle(
                size / 2f,
                size / 2f,
                size * 0.05f * step,
                paint
            )
        }

        paint.style = Paint.Style.FILL
        paint.color = 0xFFE91E63.toInt()
        canvas.drawCircle(size / 2f, size / 2f, size * 0.035f, paint)
        artCache[index] = bitmap
        return bitmap
    }
}
