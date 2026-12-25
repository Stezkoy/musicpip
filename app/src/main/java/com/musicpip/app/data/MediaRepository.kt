package com.musicpip.app.data

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Log
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController as Media3Controller
import androidx.media3.session.SessionToken
import com.musicpip.app.BuildConfig
import com.musicpip.app.R
import com.musicpip.app.service.MediaNotificationListener
import com.musicpip.app.util.ActionMatcher
import com.musicpip.app.util.BitmapUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.abs

class MediaRepository private constructor(private val appContext: Context) {

    companion object {
        const val YANDEX_PACKAGE = "ru.yandex.music"
        const val YANDEX_RADIO_PACKAGE = "ru.yandex.mobile.fmradio"
        const val KION_PACKAGE = "ru.mts.music.android"
        const val ZVUK_PACKAGE = "com.zvooq.openplay"
        const val MURGLAR_PACKAGE = "com.badmanners.murglar2"
        const val VK_MUSIC_PACKAGE = "com.uma.musicvk"
        private const val PREFS = "musicpip"
        private const val KEY_MODE = "player_mode"
        private const val MODE_UNIVERSAL = "universal"
        private const val MODE_YANDEX = "yandex"
        private const val MODE_YANDEX_RADIO = "yandex_radio"
        private const val MODE_KION = "kion"
        private const val MODE_ZVUK = "zvuk"
        private const val MODE_MURGLAR = "murglar"
        private const val MODE_VK_MUSIC = "vk_music"
        private const val NOTIFICATION_DURATION_MIN_MS = 10_000L
        private const val ART_RETRY_MS = 5_000L
        private const val YANDEX_LIKE_STATE =
            "com.yandex.music.media.metadata.like_state"

        @Volatile
        private var instance: MediaRepository? = null

        fun get(context: Context): MediaRepository {
            return instance ?: synchronized(this) {
                instance ?: MediaRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val appInfo = AppInfoCache(appContext)
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessionManager =
        appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    private val listenerComponent =
        ComponentName(appContext, MediaNotificationListener::class.java)

    private var mode: PlayerMode = PlayerMode.fromPref(prefs.getString(KEY_MODE, null))
    private var started = false

    private val _state = MutableStateFlow(
        PlayerUiState(
            hasNotificationAccess = false,
            mode = mode,
            yandexInstalled = appInfo.isInstalled(YANDEX_PACKAGE),
            yandexRadioInstalled = appInfo.isInstalled(YANDEX_RADIO_PACKAGE),
            kionInstalled = appInfo.isInstalled(KION_PACKAGE),
            zvukInstalled = appInfo.isInstalled(ZVUK_PACKAGE),
            murglarInstalled = appInfo.isInstalled(MURGLAR_PACKAGE),
            vkMusicInstalled = appInfo.isInstalled(VK_MUSIC_PACKAGE)
        )
    )
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val activeSources = LinkedHashMap<String, Source>()
    private val notificationSources = LinkedHashMap<String, Source>()
    private val activeCallbacks = HashMap<String, MediaController.Callback>()
    private val notificationCallbacks = HashMap<String, MediaController.Callback>()
    private val notificationSnapshots = LinkedHashMap<String, NotificationSnapshot>()
    private val failedArtUris = HashMap<String, Long>()

    private var selectedSource: Source? = null
    private var tickerJob: Job? = null
    private var optimisticLike: Boolean? = null
    private var optimisticTrackKey: String? = null

    private val artUriCache = LruCache<String, Bitmap>(4)
    private var loadingArtUri: String? = null
    private var artLoadJob: Job? = null

    private val activeSessionsListener = MediaSessionManager.OnActiveSessionsChangedListener {
        if (!started) return@OnActiveSessionsChangedListener
        refreshActiveSessions()
        rebuildNotificationSources()
        refresh()
    }

    private class Source(
        val packageName: String,
        val controller: MediaController?,
        var notification: NotificationSnapshot?,
        val fromActiveSession: Boolean,
        val label: String,
        val icon: Drawable?,
        val token: MediaSession.Token?
    ) {
        val playbackState: PlaybackState? get() = controller?.playbackState
        val metadata: MediaMetadata? get() = controller?.metadata
    }

    fun start() {
        if (!NotificationAccess.isGranted(appContext)) {
            stopInternal()
            _state.value = noAccessState()
            return
        }
        if (started) {
            refresh()
            return
        }
        started = true
        try {
            sessionManager?.addOnActiveSessionsChangedListener(
                activeSessionsListener,
                listenerComponent,
                handler
            )
            refreshActiveSessions()
            rebuildNotificationSources()
            refresh()
        } catch (_: SecurityException) {
            stopInternal()
            _state.value = noAccessState()
        }
    }

    fun refreshAccess() {
        if (!NotificationAccess.isGranted(appContext)) {
            stopInternal()
            _state.value = noAccessState()
        } else {
            start()
        }
    }

    fun stop() {
        stopInternal()
    }

    fun setMode(modeId: String) {
        val newMode = PlayerMode.fromPref(modeId)
        if (mode == newMode) return
        mode = newMode
        prefs.edit().putString(KEY_MODE, newMode.prefValue).apply()
        selectedSource = null
        optimisticLike = null
        optimisticTrackKey = null
        if (started) {
            refresh()
        } else {
            _state.value = _state.value.copy(mode = newMode)
        }
    }

    fun openSelectedPlayer(): Boolean {
        val packageName = modePackage(mode) ?: return false
        val intent = appContext.packageManager.getLaunchIntentForPackage(packageName)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            appContext.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun playPause() {
        val source = selectedSource ?: return
        val controller = source.controller
        if (controller != null) {
            val playbackState = controller.playbackState
            if (playbackState?.state == PlaybackState.STATE_PLAYING ||
                playbackState?.state == PlaybackState.STATE_BUFFERING
            ) {
                controller.transportControls.pause()
            } else {
                controller.transportControls.play()
            }
            return
        }
        val snapshot = snapshotFor(source) ?: return
        val playing = _state.value.isPlaying
        val action = snapshot.actions.firstOrNull {
            if (playing) ActionMatcher.isPause(it.title) else ActionMatcher.isPlay(it.title)
        } ?: snapshot.actions.firstOrNull { ActionMatcher.isPlayPause(it) }
        send(action)
    }

    fun next() {
        val source = selectedSource ?: return
        val controller = source.controller
        if (controller != null) {
            controller.transportControls.skipToNext()
            return
        }
        send(snapshotFor(source)?.actions?.firstOrNull { ActionMatcher.isNext(it.title) })
    }

    fun previous() {
        val source = selectedSource ?: return
        val controller = source.controller
        if (controller != null) {
            controller.transportControls.skipToPrevious()
            return
        }
        send(snapshotFor(source)?.actions?.firstOrNull { ActionMatcher.isPrevious(it.title) })
    }

    fun toggleLike() {
        val current = _state.value
        if (current.likeState == LikeState.UNSUPPORTED) return
        val source = selectedSource ?: return
        val playback = source.playbackState
        val newLiked = current.likeState != LikeState.LIKED
        val likeActions = playback?.customActions.orEmpty().filter {
            ActionMatcher.isLikeAction(it.name) || ActionMatcher.isLikeAction(it.action)
        }
        val undoAction = likeActions.firstOrNull {
            ActionMatcher.isUndoLike(it.name) || ActionMatcher.isUndoLike(it.action)
        }
        val addAction = likeActions.firstOrNull {
            !ActionMatcher.isUndoLike(it.name) && !ActionMatcher.isUndoLike(it.action)
        }
        val customAction = if (newLiked) {
            addAction ?: undoAction
        } else {
            undoAction ?: addAction
        }
        val snapshot = snapshotFor(source)
        val notificationAction = snapshot?.actions?.firstOrNull { ActionMatcher.isLike(it) }
        val hasYandexLike = source.metadata?.getString(YANDEX_LIKE_STATE) != null
        if (customAction == null && notificationAction == null && !hasYandexLike) return

        val sent = when {
            customAction != null -> {
                source.controller?.transportControls?.sendCustomAction(
                    customAction.action,
                    customAction.extras
                )
                true
            }
            notificationAction != null -> send(notificationAction)
            else -> sendMedia3Like(source, newLiked)
        }
        if (!sent) return

        optimisticLike = newLiked
        optimisticTrackKey = current.trackKey
        _state.value = current.copy(
            likeState = if (newLiked) LikeState.LIKED else LikeState.NOT_LIKED
        )
        handler.postDelayed({
            if (started) refresh()
        }, 600L)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun sendMedia3Like(source: Source, like: Boolean): Boolean {
        val token = source.token ?: return false
        val executor = ContextCompat.getMainExecutor(appContext)
        val tokenFuture = SessionToken.createSessionToken(appContext, token)
        tokenFuture.addListener({
            val sessionToken = try {
                tokenFuture.get()
            } catch (_: Exception) {
                null
            } ?: return@addListener
            val controllerFuture = Media3Controller.Builder(appContext, sessionToken).buildAsync()
            controllerFuture.addListener({
                val controller = try {
                    controllerFuture.get()
                } catch (_: Exception) {
                    null
                } ?: return@addListener
                val commands = controller.availableSessionCommands.commands
                Log.d(
                    "MusicPIP",
                    "Media3 like commands: ${commands.mapNotNull { it.customAction }}"
                )
                val exact = if (like) "actionLike" else "actionUndoLike"
                val command = commands.firstOrNull { it.customAction == exact }
                    ?: commands.firstOrNull {
                        val name = it.customAction ?: return@firstOrNull false
                        ActionMatcher.isLike(name) &&
                            (if (like) {
                                !ActionMatcher.isUndoLike(name)
                            } else {
                                ActionMatcher.isUndoLike(name)
                            })
                    }
                if (command == null) {
                    controller.release()
                    return@addListener
                }
                try {
                    val result = controller.sendCustomCommand(command, Bundle.EMPTY)
                    result.addListener({
                        controller.release()
                    }, executor)
                } catch (_: Exception) {
                    controller.release()
                }
            }, executor)
        }, executor)
        return true
    }

    fun playerOptions(): List<PlayerOptionData> {
        val current = _state.value
        val universalSubtitle = current.playingSourceLabel
            ?.let { appContext.getString(R.string.player_current, it) }
            ?: appContext.getString(R.string.player_automatic)
        val options = mutableListOf(
            PlayerOptionData(
                id = MODE_UNIVERSAL,
                title = appContext.getString(R.string.player_universal),
                subtitle = universalSubtitle,
                icon = genericIcon(),
                monochromeIcon = true,
                selected = mode == PlayerMode.UNIVERSAL,
                enabled = true
            ),
            modeOption(
                id = MODE_YANDEX,
                packageName = YANDEX_PACKAGE,
                fallbackTitleRes = R.string.player_yandex,
                installed = current.yandexInstalled,
                selected = mode == PlayerMode.YANDEX,
                notInstalledRes = R.string.player_not_installed
            ),
            modeOption(
                id = MODE_YANDEX_RADIO,
                packageName = YANDEX_RADIO_PACKAGE,
                fallbackTitleRes = R.string.player_yandex_radio,
                installed = current.yandexRadioInstalled,
                selected = mode == PlayerMode.YANDEX_RADIO,
                notInstalledRes = R.string.player_not_installed_n
            ),
            modeOption(
                id = MODE_KION,
                packageName = KION_PACKAGE,
                fallbackTitleRes = R.string.player_kion,
                installed = current.kionInstalled,
                selected = mode == PlayerMode.KION,
                notInstalledRes = R.string.player_not_installed
            ),
            modeOption(
                id = MODE_ZVUK,
                packageName = ZVUK_PACKAGE,
                fallbackTitleRes = R.string.player_zvuk,
                installed = current.zvukInstalled,
                selected = mode == PlayerMode.ZVUK,
                notInstalledRes = R.string.player_not_installed_m
            ),
            modeOption(
                id = MODE_MURGLAR,
                packageName = MURGLAR_PACKAGE,
                fallbackTitleRes = R.string.player_murglar,
                installed = current.murglarInstalled,
                selected = mode == PlayerMode.MURGLAR,
                notInstalledRes = R.string.player_not_installed_m
            ),
            modeOption(
                id = MODE_VK_MUSIC,
                packageName = VK_MUSIC_PACKAGE,
                fallbackTitleRes = R.string.player_vk_music,
                installed = current.vkMusicInstalled,
                selected = mode == PlayerMode.VK_MUSIC,
                notInstalledRes = R.string.player_not_installed
            )
        )
        options += PlayerOptionData(
            id = "settings",
            title = appContext.getString(R.string.settings_title),
            subtitle = null,
            icon = ContextCompat.getDrawable(appContext, R.drawable.ic_settings),
            monochromeIcon = true,
            selected = false,
            enabled = true
        )
        return options
    }

    private fun modeOption(
        id: String,
        packageName: String,
        fallbackTitleRes: Int,
        installed: Boolean,
        selected: Boolean,
        notInstalledRes: Int
    ): PlayerOptionData {
        val icon = if (installed) appInfo.icon(packageName) else null
        val title = if (installed) {
            appInfo.label(packageName)
        } else {
            appContext.getString(fallbackTitleRes)
        }
        return PlayerOptionData(
            id = id,
            title = title,
            subtitle = if (installed) null else appContext.getString(notInstalledRes),
            icon = icon ?: musicIcon(),
            monochromeIcon = icon == null,
            selected = selected,
            enabled = installed
        )
    }

    fun diagnostics(): String {
        val current = _state.value
        return buildString {
            appendLine("MusicPIP ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})")
            appendLine("Notification access: ${NotificationAccess.isGranted(appContext)}")
            appendLine("Mode: ${mode.prefValue}")
            appendLine(
                "Installed: yandex=${current.yandexInstalled} " +
                    "radio=${current.yandexRadioInstalled} " +
                    "kion=${current.kionInstalled} zvuk=${current.zvukInstalled} " +
                    "murglar=${current.murglarInstalled} vk_music=${current.vkMusicInstalled}"
            )
            appendLine("Started: $started")
            appendLine("Selected: ${selectedSource?.packageName ?: "-"}")
            appendLine("Has session: ${current.hasSession}")
            appendLine("Playing source: ${current.playingSourceLabel ?: "-"}")
            appendLine()
            appendLine("Active sessions:")
            if (activeSources.isEmpty()) appendLine("  (none)")
            activeSources.values.forEach { describeSource(this, it) }
            appendLine()
            appendLine("Notification controls:")
            if (notificationSources.isEmpty()) appendLine("  (none)")
            notificationSources.values.forEach { describeSource(this, it) }
            appendLine()
            appendLine("Notifications:")
            if (notificationSnapshots.isEmpty()) appendLine("  (none)")
            notificationSnapshots.values.forEach { snapshot ->
                appendLine("• ${snapshot.packageName} id=${snapshot.id} token=${snapshot.token != null}")
                appendLine("  title=${snapshot.title}")
                appendLine("  text=${snapshot.text}")
                appendLine("  actions=${snapshot.actions.joinToString { "${it.title}[${it.semanticAction}]" }}")
                appendLine("  progress=${snapshot.progress}/${snapshot.progressMax} playing=${snapshot.isPlayingGuess}")
            }
        }
    }

    fun onListenerConnected(activeNotifications: List<StatusBarNotification>) {
        handler.post {
            notificationSnapshots.clear()
            for (sbn in activeNotifications) {
                val snapshot = try {
                    NotificationParser.parse(appContext, sbn)
                } catch (_: Exception) {
                    null
                } ?: continue
                notificationSnapshots[snapshot.packageName] = snapshot
            }
            if (started) {
                rebuildNotificationSources()
                refresh()
            }
        }
    }

    fun onNotificationPosted(sbn: StatusBarNotification) {
        handler.post {
            val snapshot = try {
                NotificationParser.parse(appContext, sbn)
            } catch (_: Exception) {
                null
            } ?: return@post
            notificationSnapshots[snapshot.packageName] = snapshot
            if (started) {
                rebuildNotificationSources()
                refresh()
            }
        }
    }

    fun onNotificationRemoved(sbn: StatusBarNotification) {
        handler.post {
            val existing = notificationSnapshots[sbn.packageName] ?: return@post
            if (existing.id != sbn.id) return@post
            notificationSnapshots.remove(sbn.packageName)
            if (started) {
                rebuildNotificationSources()
                refresh()
            }
        }
    }

    fun onListenerDisconnected() {
        handler.post {
            notificationSnapshots.clear()
            if (started) {
                rebuildNotificationSources()
                refresh()
            }
        }
    }

    private fun stopInternal() {
        if (!started) return
        started = false
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(activeSessionsListener)
        } catch (_: Exception) {
            // Ignore: listener might already be gone.
        }
        unregisterAllCallbacks()
        activeSources.clear()
        notificationSources.clear()
        selectedSource = null
        cancelTicker()
        artLoadJob?.cancel()
        artLoadJob = null
        loadingArtUri = null
    }

    private fun unregisterAllCallbacks() {
        activeCallbacks.forEach { (pkg, callback) ->
            activeSources[pkg]?.controller?.unregisterCallback(callback)
        }
        notificationCallbacks.forEach { (pkg, callback) ->
            notificationSources[pkg]?.controller?.unregisterCallback(callback)
        }
        activeCallbacks.clear()
        notificationCallbacks.clear()
    }

    private fun unregisterActiveCallbacks() {
        activeCallbacks.forEach { (pkg, callback) ->
            activeSources[pkg]?.controller?.unregisterCallback(callback)
        }
        activeCallbacks.clear()
    }

    private fun refreshActiveSessions() {
        if (!started) return
        val controllers = try {
            sessionManager?.getActiveSessions(listenerComponent).orEmpty()
        } catch (_: SecurityException) {
            stopInternal()
            _state.value = noAccessState()
            return
        }

        unregisterActiveCallbacks()
        activeSources.clear()

        val byPackage = LinkedHashMap<String, MediaController>()
        for (controller in controllers) {
            try {
                val packageName = controller.packageName
                if (packageName.isNullOrBlank()) continue
                val current = byPackage[packageName]
                if (current == null || preferController(controller, current)) {
                    byPackage[packageName] = controller
                }
            } catch (_: Exception) {
                // A session can disappear between getActiveSessions() and this call.
            }
        }

        for ((packageName, controller) in byPackage) {
            try {
                val callback = createControllerCallback()
                controller.registerCallback(callback, handler)
                val source = Source(
                    packageName = packageName,
                    controller = controller,
                    notification = notificationSnapshots[packageName],
                    fromActiveSession = true,
                    label = appInfo.label(packageName),
                    icon = appInfo.icon(packageName),
                    token = controller.sessionToken
                )
                activeSources[packageName] = source
                activeCallbacks[packageName] = callback
            } catch (_: Exception) {
                // Ignore broken sessions, the next refresh will clean them up.
            }
        }
    }

    private fun preferController(candidate: MediaController, current: MediaController): Boolean {
        val candidatePlaying = candidate.playbackState?.state == PlaybackState.STATE_PLAYING
        val currentPlaying = current.playbackState?.state == PlaybackState.STATE_PLAYING
        if (candidatePlaying != currentPlaying) return candidatePlaying
        val candidateHasMetadata = candidate.metadata != null
        val currentHasMetadata = current.metadata != null
        if (candidateHasMetadata != currentHasMetadata) return candidateHasMetadata
        return false
    }

    private fun createControllerCallback(): MediaController.Callback =
        object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                if (started) refresh()
            }

            override fun onMetadataChanged(metadata: MediaMetadata?) {
                if (started) refresh()
            }

            override fun onSessionDestroyed() {
                if (!started) return
                handler.post {
                    if (!started) return@post
                    refreshActiveSessions()
                    rebuildNotificationSources()
                    refresh()
                }
            }
        }

    private fun rebuildNotificationSources() {
        if (!started) return

        val toRemove = notificationSources.keys.filter { packageName ->
            activeSources.containsKey(packageName) ||
                !notificationSnapshots.containsKey(packageName)
        }
        for (packageName in toRemove) {
            notificationCallbacks.remove(packageName)?.let { callback ->
                notificationSources[packageName]?.controller?.unregisterCallback(callback)
            }
            notificationSources.remove(packageName)
        }

        for ((packageName, snapshot) in notificationSnapshots) {
            if (activeSources.containsKey(packageName)) continue
            val existing = notificationSources[packageName]
            if (existing != null && existing.token == snapshot.token) {
                existing.notification = snapshot
                continue
            }
            if (existing != null) {
                notificationCallbacks.remove(packageName)?.let { callback ->
                    existing.controller?.unregisterCallback(callback)
                }
                notificationSources.remove(packageName)
            }

            val controller = snapshot.token?.let { token ->
                try {
                    MediaController(appContext, token)
                } catch (_: Exception) {
                    null
                }
            }
            val source = Source(
                packageName = packageName,
                controller = controller,
                notification = snapshot,
                fromActiveSession = false,
                label = appInfo.label(packageName),
                icon = appInfo.icon(packageName),
                token = snapshot.token
            )
            notificationSources[packageName] = source
            if (controller != null) {
                try {
                    val callback = createControllerCallback()
                    controller.registerCallback(callback, handler)
                    notificationCallbacks[packageName] = callback
                } catch (_: Exception) {
                    // The session can die while we are wiring it up.
                }
            }
        }
    }

    private fun refresh() {
        if (!started) return
        if (!NotificationAccess.isGranted(appContext)) {
            stopInternal()
            _state.value = noAccessState()
            return
        }

        activeSources.values.forEach { source ->
            source.notification = notificationSnapshots[source.packageName]
        }

        val candidates = LinkedHashMap<String, Source>()
        activeSources.forEach { (packageName, source) -> candidates[packageName] = source }
        notificationSources.forEach { (packageName, source) ->
            if (!candidates.containsKey(packageName)) candidates[packageName] = source
        }
        val candidateList = candidates.values.toList()

        val playingSource = candidateList.firstOrNull { isPlaying(it) }
        val playingLabel = playingSource?.label

        val selected = when (mode) {
            PlayerMode.YANDEX -> candidateList.firstOrNull { isYandex(it) }
            PlayerMode.YANDEX_RADIO -> candidateList.firstOrNull { isYandexRadio(it) }
            PlayerMode.KION -> candidateList.firstOrNull { isKion(it) }
            PlayerMode.ZVUK -> candidateList.firstOrNull { isZvuk(it) }
            PlayerMode.MURGLAR -> candidateList.firstOrNull { isMurglar(it) }
            PlayerMode.VK_MUSIC -> candidateList.firstOrNull { isVkMusic(it) }
            PlayerMode.UNIVERSAL -> selectUniversal(candidateList, selectedSource)
        }
        selectedSource = selected

        val newState = try {
            buildState(selected, playingLabel)
        } catch (_: Exception) {
            null
        } ?: return
        if (optimisticTrackKey != null && optimisticTrackKey != newState.trackKey) {
            optimisticLike = null
            optimisticTrackKey = null
        }
        if (_state.value != newState) {
            _state.value = newState
        }
        updateTicker(newState)
    }

    private fun selectUniversal(candidates: List<Source>, previous: Source?): Source? {
        val previousMatch = previous?.let { old ->
            candidates.firstOrNull { it.packageName == old.packageName }
        }
        if (previousMatch != null && isPlaying(previousMatch)) {
            return previousMatch
        }
        val playing = candidates.filter { isPlaying(it) }
        if (playing.isNotEmpty()) {
            return playing.maxByOrNull { source ->
                source.playbackState?.lastPositionUpdateTime
                    ?: source.notification?.postTime
                    ?: 0L
            } ?: playing.first()
        }
        if (previousMatch != null) return previousMatch
        return candidates.firstOrNull { it.metadata != null || it.notification?.title != null }
            ?: candidates.firstOrNull()
    }

    private fun modePackage(mode: PlayerMode): String? = when (mode) {
        PlayerMode.UNIVERSAL -> null
        PlayerMode.YANDEX -> YANDEX_PACKAGE
        PlayerMode.YANDEX_RADIO -> YANDEX_RADIO_PACKAGE
        PlayerMode.KION -> KION_PACKAGE
        PlayerMode.ZVUK -> ZVUK_PACKAGE
        PlayerMode.MURGLAR -> MURGLAR_PACKAGE
        PlayerMode.VK_MUSIC -> VK_MUSIC_PACKAGE
    }

    private fun modeNameRes(mode: PlayerMode): Int = when (mode) {
        PlayerMode.UNIVERSAL -> R.string.player_universal
        PlayerMode.YANDEX -> R.string.player_yandex
        PlayerMode.YANDEX_RADIO -> R.string.player_yandex_radio
        PlayerMode.KION -> R.string.player_kion
        PlayerMode.ZVUK -> R.string.player_zvuk
        PlayerMode.MURGLAR -> R.string.player_murglar
        PlayerMode.VK_MUSIC -> R.string.player_vk_music
    }

    private fun isModeInstalled(mode: PlayerMode): Boolean =
        modePackage(mode)?.let { appInfo.isInstalled(it) } ?: true

    private fun canLaunchPackage(packageName: String): Boolean =
        appContext.packageManager.getLaunchIntentForPackage(packageName) != null

    private fun modeEmptyTitleRes(mode: PlayerMode, installed: Boolean): Int = when (mode) {
        PlayerMode.UNIVERSAL -> R.string.empty_no_player_title
        PlayerMode.YANDEX -> if (installed) {
            R.string.empty_yandex_title
        } else {
            R.string.empty_yandex_missing_title
        }
        PlayerMode.YANDEX_RADIO -> if (installed) {
            R.string.empty_yandex_radio_title
        } else {
            R.string.empty_yandex_radio_missing_title
        }
        PlayerMode.KION -> if (installed) {
            R.string.empty_kion_title
        } else {
            R.string.empty_kion_missing_title
        }
        PlayerMode.ZVUK -> if (installed) {
            R.string.empty_zvuk_title
        } else {
            R.string.empty_zvuk_missing_title
        }
        PlayerMode.MURGLAR -> if (installed) {
            R.string.empty_murglar_title
        } else {
            R.string.empty_murglar_missing_title
        }
        PlayerMode.VK_MUSIC -> if (installed) {
            R.string.empty_vk_music_title
        } else {
            R.string.empty_vk_music_missing_title
        }
    }

    private fun modeEmptySubtitleRes(mode: PlayerMode, installed: Boolean): Int = when (mode) {
        PlayerMode.UNIVERSAL -> R.string.empty_no_player_subtitle
        PlayerMode.YANDEX -> if (installed) {
            R.string.empty_yandex_subtitle
        } else {
            R.string.empty_yandex_missing_subtitle
        }
        PlayerMode.YANDEX_RADIO -> if (installed) {
            R.string.empty_yandex_radio_subtitle
        } else {
            R.string.empty_yandex_radio_missing_subtitle
        }
        PlayerMode.KION -> if (installed) {
            R.string.empty_kion_subtitle
        } else {
            R.string.empty_kion_missing_subtitle
        }
        PlayerMode.ZVUK -> if (installed) {
            R.string.empty_zvuk_subtitle
        } else {
            R.string.empty_zvuk_missing_subtitle
        }
        PlayerMode.MURGLAR -> if (installed) {
            R.string.empty_murglar_subtitle
        } else {
            R.string.empty_murglar_missing_subtitle
        }
        PlayerMode.VK_MUSIC -> if (installed) {
            R.string.empty_vk_music_subtitle
        } else {
            R.string.empty_vk_music_missing_subtitle
        }
    }

    private fun buildState(selected: Source?, playingLabel: String?): PlayerUiState {
        val yandexInstalled = appInfo.isInstalled(YANDEX_PACKAGE)
        val yandexRadioInstalled = appInfo.isInstalled(YANDEX_RADIO_PACKAGE)
        val kionInstalled = appInfo.isInstalled(KION_PACKAGE)
        val zvukInstalled = appInfo.isInstalled(ZVUK_PACKAGE)
        val murglarInstalled = appInfo.isInstalled(MURGLAR_PACKAGE)
        val vkMusicInstalled = appInfo.isInstalled(VK_MUSIC_PACKAGE)
        if (selected == null) {
            val installed = isModeInstalled(mode)
            val emptyTitle = appContext.getString(modeEmptyTitleRes(mode, installed))
            val emptySubtitle = appContext.getString(modeEmptySubtitleRes(mode, installed))
            val headerPackage = modePackage(mode)
            val headerIconDrawable = headerPackage?.let { appInfo.icon(it) }
            val headerTitle = when {
                headerPackage == null -> appContext.getString(R.string.player_universal)
                installed -> appInfo.label(headerPackage)
                else -> appContext.getString(modeNameRes(mode))
            }
            val headerIcon = if (headerPackage == null) {
                genericIcon()
            } else {
                headerIconDrawable ?: musicIcon()
            }
            val canOpenPlayer = headerPackage != null &&
                installed &&
                canLaunchPackage(headerPackage)
            return PlayerUiState(
                hasNotificationAccess = true,
                mode = mode,
                sourcePackage = null,
                headerTitle = headerTitle,
                headerIcon = headerIcon,
                headerIconMonochrome = headerPackage == null || headerIconDrawable == null,
                title = "",
                artist = "",
                artwork = null,
                artworkKey = "empty|${mode.prefValue}",
                trackKey = "empty|${mode.prefValue}",
                durationMs = 0L,
                positionMs = 0L,
                isPlaying = false,
                canPlayPause = false,
                canSkipNext = false,
                canSkipPrevious = false,
                canOpenPlayer = canOpenPlayer,
                likeState = LikeState.UNSUPPORTED,
                hasSession = false,
                emptyTitle = emptyTitle,
                emptySubtitle = emptySubtitle,
                yandexInstalled = yandexInstalled,
                yandexRadioInstalled = yandexRadioInstalled,
                kionInstalled = kionInstalled,
                zvukInstalled = zvukInstalled,
                murglarInstalled = murglarInstalled,
                vkMusicInstalled = vkMusicInstalled,
                playingSourceLabel = playingLabel
            )
        }

        val metadata = selected.metadata
        val playback = selected.playbackState
        val snapshot = selected.notification ?: notificationSnapshots[selected.packageName]

        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata?.description?.title?.toString()
            ?: snapshot?.title
            ?: selected.label
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: metadata?.description?.subtitle?.toString()
            ?: snapshot?.text
            ?: ""
        val album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val notificationDuration = snapshot?.progressMax?.toLong()
            ?.takeIf { it > NOTIFICATION_DURATION_MIN_MS }
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)
            ?.takeIf { it > 0L }
            ?: notificationDuration
            ?: 0L
        val position = when {
            playback != null -> currentPosition(playback, duration)
            snapshot?.progress != null -> snapshot.progress.toLong()
            else -> 0L
        }
        val isPlaying = when {
            playback != null -> playback.state == PlaybackState.STATE_PLAYING ||
                playback.state == PlaybackState.STATE_BUFFERING
            else -> snapshot?.isPlayingGuess == true
        }
        val directArtwork = resolveDirectArtwork(metadata)
        val isKion = selected.packageName == KION_PACKAGE
        val kionPlaceholder = directArtwork != null &&
            isKion &&
            isKionPlaceholder(directArtwork)
        val artwork = if (kionPlaceholder) {
            null
        } else {
            resolveArtwork(directArtwork, metadata, snapshot, allowSnapshot = !isKion)
        }
        val trackKey = buildString {
            append(selected.packageName)
            append('|')
            append(title)
            append('|')
            append(artist)
            append('|')
            append(album)
        }
        val artworkKey = if (kionPlaceholder) {
            "$trackKey|kion-placeholder"
        } else {
            buildArtworkKey(
                trackKey,
                directArtwork,
                metadata,
                snapshot,
                allowSnapshot = !isKion
            )
        }

        val canPlayPause = if (playback != null) {
            supportsAction(playback, PlaybackState.ACTION_PLAY_PAUSE) ||
                supportsAction(playback, PlaybackState.ACTION_PLAY) ||
                supportsAction(playback, PlaybackState.ACTION_PAUSE)
        } else {
            snapshot?.actions?.any { ActionMatcher.isPlayPause(it) } == true
        }
        val canSkipNext = if (playback != null) {
            supportsAction(playback, PlaybackState.ACTION_SKIP_TO_NEXT)
        } else {
            snapshot?.actions?.any { ActionMatcher.isNext(it.title) } == true
        }
        val canSkipPrevious = if (playback != null) {
            supportsAction(playback, PlaybackState.ACTION_SKIP_TO_PREVIOUS)
        } else {
            snapshot?.actions?.any { ActionMatcher.isPrevious(it.title) } == true
        }

        val likeState = resolveLikeState(metadata, playback, snapshot, trackKey)
        val headerPackage = modePackage(mode)
        val headerIconDrawable = headerPackage?.let { appInfo.icon(it) }
        val headerTitle = when {
            headerPackage == null -> selected.label
            isModeInstalled(mode) -> appInfo.label(headerPackage)
            else -> appContext.getString(modeNameRes(mode))
        }
        val headerIcon = if (headerPackage == null) {
            selected.icon ?: genericIcon()
        } else {
            headerIconDrawable ?: musicIcon()
        }
        val headerIconMonochrome = if (headerPackage == null) {
            selected.icon == null
        } else {
            headerIconDrawable == null
        }

        return PlayerUiState(
            hasNotificationAccess = true,
            mode = mode,
            sourcePackage = selected.packageName,
            headerTitle = headerTitle,
            headerIcon = headerIcon,
            headerIconMonochrome = headerIconMonochrome,
            title = title,
            artist = artist,
            artwork = artwork,
            artworkKey = artworkKey,
            trackKey = trackKey,
            durationMs = duration,
            positionMs = position,
            isPlaying = isPlaying,
            canPlayPause = canPlayPause,
            canSkipNext = canSkipNext,
            canSkipPrevious = canSkipPrevious,
            likeState = likeState,
            hasSession = true,
            emptyTitle = "",
            emptySubtitle = "",
            yandexInstalled = yandexInstalled,
            yandexRadioInstalled = yandexRadioInstalled,
            kionInstalled = kionInstalled,
            zvukInstalled = zvukInstalled,
            murglarInstalled = murglarInstalled,
            vkMusicInstalled = vkMusicInstalled,
            playingSourceLabel = playingLabel
        )
    }

    private fun resolveLikeState(
        metadata: MediaMetadata?,
        playback: PlaybackState?,
        snapshot: NotificationSnapshot?,
        trackKey: String
    ): LikeState {
        if (mode == PlayerMode.UNIVERSAL) return LikeState.UNSUPPORTED
        val yandexLikeState = metadata?.getString(YANDEX_LIKE_STATE)
            ?.trim()
            ?.lowercase(Locale.ROOT)
        val yandexLiked: Boolean? = when (yandexLikeState) {
            "liked" -> true
            "neutral", "disliked" -> false
            else -> null
        }
        val rating = metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
            ?: metadata?.getRating(MediaMetadata.METADATA_KEY_RATING)
        val ratingLiked: Boolean? = if (rating != null && rating.isRated) {
            when (rating.ratingStyle) {
                Rating.RATING_HEART -> rating.hasHeart()
                Rating.RATING_THUMB_UP_DOWN -> rating.isThumbUp()
                else -> null
            }
        } else {
            null
        }
        val likeActions = playback?.customActions.orEmpty().filter {
            ActionMatcher.isLikeAction(it.name) || ActionMatcher.isLikeAction(it.action)
        }
        val customAction = likeActions.firstOrNull()
        val undoLikeAction = likeActions.firstOrNull {
            ActionMatcher.isUndoLike(it.name) || ActionMatcher.isUndoLike(it.action)
        }
        val addLikeAction = likeActions.firstOrNull {
            !ActionMatcher.isUndoLike(it.name) && !ActionMatcher.isUndoLike(it.action)
        }
        val notificationAction = snapshot?.actions?.firstOrNull { ActionMatcher.isLike(it) }
        val hasLikeAction = customAction != null ||
            notificationAction != null ||
            yandexLikeState != null
        if (!hasLikeAction) return LikeState.UNSUPPORTED
        if (yandexLiked != null) {
            return if (yandexLiked) LikeState.LIKED else LikeState.NOT_LIKED
        }
        if (ratingLiked != null) {
            return if (ratingLiked) LikeState.LIKED else LikeState.NOT_LIKED
        }
        if (optimisticTrackKey == trackKey) {
            optimisticLike?.let { return if (it) LikeState.LIKED else LikeState.NOT_LIKED }
        }
        if (notificationAction != null && ActionMatcher.impliesLiked(notificationAction)) {
            return LikeState.LIKED
        }
        if (undoLikeAction != null && addLikeAction == null) return LikeState.LIKED
        return LikeState.NOT_LIKED
    }

    private fun supportsAction(playback: PlaybackState, action: Long): Boolean {
        val actions = playback.actions
        if (actions == 0L) return true
        return (actions and action) != 0L
    }

    private fun resolveDirectArtwork(metadata: MediaMetadata?): Bitmap? {
        return metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
    }

    private fun resolveArtwork(
        direct: Bitmap?,
        metadata: MediaMetadata?,
        snapshot: NotificationSnapshot?,
        allowSnapshot: Boolean = true
    ): Bitmap? {
        if (direct != null) return direct

        val uri = metadataArtUri(metadata)
        if (!uri.isNullOrBlank()) {
            val cached = artUriCache.get(uri)
            if (cached != null) return cached
            if (shouldRetryUri(uri)) {
                loadArtworkUri(uri)
            }
            // Пока настоящая обложка грузится/не загрузилась, не показываем
            // иконку приложения из large icon. Пусть будет наш placeholder.
            return null
        }
        if (!allowSnapshot) return null
        return snapshot?.largeIcon
    }

    private fun buildArtworkKey(
        trackKey: String,
        direct: Bitmap?,
        metadata: MediaMetadata?,
        snapshot: NotificationSnapshot?,
        allowSnapshot: Boolean = true
    ): String {
        if (direct != null) {
            return "$trackKey|direct:${artworkFingerprint(direct)}"
        }

        val snapshotKey = snapshot?.let { "${it.id}:${it.postTime}" } ?: "none"
        val uri = metadataArtUri(metadata)
        if (!uri.isNullOrBlank()) {
            return when {
                artUriCache.get(uri) != null -> "$trackKey|uri:$uri"
                shouldRetryUri(uri) -> "$trackKey|uri-pending:$uri|$snapshotKey"
                else -> "$trackKey|uri-failed:$uri|$snapshotKey"
            }
        }
        if (allowSnapshot && snapshot?.largeIcon != null) {
            return "$trackKey|snapshot:$snapshotKey"
        }
        return "$trackKey|none"
    }

    private fun isKionPlaceholder(bitmap: Bitmap): Boolean {
        if (maxOf(bitmap.width, bitmap.height) > 200) return false
        val stepX = (bitmap.width / 8).coerceAtLeast(1)
        val stepY = (bitmap.height / 8).coerceAtLeast(1)
        var minR = 255
        var minG = 255
        var minB = 255
        var maxR = 0
        var maxG = 0
        var maxB = 0
        try {
            var y = 0
            while (y < bitmap.height) {
                var x = 0
                while (x < bitmap.width) {
                    val color = bitmap.getPixel(x, y)
                    val r = (color shr 16) and 0xFF
                    val g = (color shr 8) and 0xFF
                    val b = color and 0xFF
                    if (r < minR) minR = r
                    if (r > maxR) maxR = r
                    if (g < minG) minG = g
                    if (g > maxG) maxG = g
                    if (b < minB) minB = b
                    if (b > maxB) maxB = b
                    x += stepX
                }
                y += stepY
            }
        } catch (_: Exception) {
            return false
        }
        return maxOf(maxR - minR, maxG - minG, maxB - minB) <= 20
    }

    private fun artworkFingerprint(bitmap: Bitmap): Int {
        var hash = bitmap.width
        hash = hash * 31 + bitmap.height
        val stepX = (bitmap.width / 16).coerceAtLeast(1)
        val stepY = (bitmap.height / 16).coerceAtLeast(1)
        return try {
            var y = 0
            while (y < bitmap.height) {
                var x = 0
                while (x < bitmap.width) {
                    hash = hash * 31 + bitmap.getPixel(x, y)
                    x += stepX
                }
                y += stepY
            }
            hash
        } catch (_: Exception) {
            hash
        }
    }

    private fun shouldRetryUri(uri: String): Boolean {
        val failedAt = failedArtUris[uri] ?: return true
        return SystemClock.elapsedRealtime() - failedAt >= ART_RETRY_MS
    }

    private fun metadataArtUri(metadata: MediaMetadata?): String? {
        return metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ART_URI)
    }

    private fun loadArtworkUri(uri: String) {
        if (loadingArtUri == uri) return
        loadingArtUri = uri
        artLoadJob?.cancel()
        artLoadJob = scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    appContext.contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                } catch (_: Exception) {
                    null
                }
            }
            if (bitmap != null) {
                val scaled = BitmapUtils.scaleDown(bitmap, 1024)
                artUriCache.put(uri, scaled)
                if (scaled !== bitmap) bitmap.recycle()
                failedArtUris.remove(uri)
            } else {
                failedArtUris[uri] = SystemClock.elapsedRealtime()
            }
            if (loadingArtUri == uri) loadingArtUri = null
            if (started) refresh()
        }
    }

    private fun currentPosition(playback: PlaybackState, duration: Long): Long {
        val base = playback.position.coerceAtLeast(0L)
        val elapsed = if (playback.state == PlaybackState.STATE_PLAYING &&
            playback.lastPositionUpdateTime > 0L
        ) {
            (SystemClock.elapsedRealtime() - playback.lastPositionUpdateTime).coerceAtLeast(0L)
        } else {
            0L
        }
        val speed = playback.playbackSpeed.takeIf { it > 0f } ?: 1f
        val position = base + (elapsed * speed).toLong()
        return if (duration > 0L) {
            position.coerceIn(0L, duration)
        } else {
            position.coerceAtLeast(0L)
        }
    }

    private fun snapshotFor(source: Source): NotificationSnapshot? {
        return source.notification ?: notificationSnapshots[source.packageName]
    }

    private fun send(action: NotificationActionInfo?): Boolean {
        val pendingIntent = action?.pendingIntent ?: return false
        return try {
            pendingIntent.send()
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        }
    }

    private fun isPlaying(source: Source): Boolean {
        val playback = source.playbackState
        if (playback != null) {
            return playback.state == PlaybackState.STATE_PLAYING ||
                playback.state == PlaybackState.STATE_BUFFERING
        }
        return source.notification?.isPlayingGuess == true
    }

    private fun isYandex(source: Source): Boolean {
        if (source.packageName == YANDEX_PACKAGE) return true
        val label = source.label.lowercase(Locale.ROOT)
        return label.contains("яндекс музыка") || label.contains("yandex music")
    }

    private fun isYandexRadio(source: Source): Boolean {
        if (source.packageName == YANDEX_RADIO_PACKAGE) return true
        val label = source.label.lowercase(Locale.ROOT)
        return label.contains("яндекс радио") || label.contains("yandex radio")
    }

    private fun isKion(source: Source): Boolean {
        if (source.packageName == KION_PACKAGE) return true
        val label = source.label.lowercase(Locale.ROOT)
        return label.contains("кион") || label.contains("kion") ||
            label.contains("мтс музыка") || label.contains("mts music")
    }

    private fun isZvuk(source: Source): Boolean {
        if (source.packageName == ZVUK_PACKAGE) return true
        val label = source.label.lowercase(Locale.ROOT)
        return label.contains("звук") || label.contains("zvuk")
    }

    private fun isMurglar(source: Source): Boolean {
        if (source.packageName == MURGLAR_PACKAGE) return true
        val label = source.label.lowercase(Locale.ROOT)
        return label.contains("murglar")
    }

    private fun isVkMusic(source: Source): Boolean {
        if (source.packageName == VK_MUSIC_PACKAGE) return true
        val label = source.label.lowercase(Locale.ROOT)
        return label.contains("vk music") || label.contains("vk музыка")
    }

    private fun updateTicker(state: PlayerUiState) {
        val shouldTick = started &&
            state.hasSession &&
            state.isPlaying &&
            state.durationMs > 0L &&
            selectedSource?.controller != null
        if (shouldTick) {
            startTicker()
        } else {
            cancelTicker()
        }
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                delay(500L)
                updatePositionTick()
            }
        }
    }

    private fun updatePositionTick() {
        if (!started) return
        val playback = selectedSource?.controller?.playbackState ?: return
        if (playback.state != PlaybackState.STATE_PLAYING) return
        val state = _state.value
        if (!state.hasSession || state.durationMs <= 0L) return
        val position = currentPosition(playback, state.durationMs)
        if (abs(position - state.positionMs) >= 200L) {
            _state.value = state.copy(positionMs = position)
        }
    }

    private fun cancelTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun noAccessState(): PlayerUiState {
        return PlayerUiState(
            hasNotificationAccess = false,
            mode = mode,
            yandexInstalled = appInfo.isInstalled(YANDEX_PACKAGE),
            yandexRadioInstalled = appInfo.isInstalled(YANDEX_RADIO_PACKAGE),
            kionInstalled = appInfo.isInstalled(KION_PACKAGE),
            zvukInstalled = appInfo.isInstalled(ZVUK_PACKAGE),
            murglarInstalled = appInfo.isInstalled(MURGLAR_PACKAGE),
            vkMusicInstalled = appInfo.isInstalled(VK_MUSIC_PACKAGE)
        )
    }

    private fun genericIcon(): Drawable? =
        ContextCompat.getDrawable(appContext, R.drawable.ic_universal)

    private fun musicIcon(): Drawable? =
        ContextCompat.getDrawable(appContext, R.drawable.ic_music_note)

    private fun describeSource(sb: StringBuilder, source: Source) {
        val playback = source.playbackState
        val metadata = source.metadata
        val snapshot = source.notification ?: notificationSnapshots[source.packageName]
        sb.appendLine("• ${source.packageName} (${source.label})")
        sb.appendLine("  active=${source.fromActiveSession} controller=${source.controller != null}")
        sb.appendLine("  state=${playbackStateName(playback?.state)}")
        sb.appendLine("  actions=${playback?.actions?.let { "0x" + it.toString(16) } ?: "-"}")
        sb.appendLine("  title=${metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)}")
        sb.appendLine("  artist=${metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)}")
        sb.appendLine("  duration=${metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)}")
        sb.appendLine("  metadataKeys=${metadata?.keySet()?.joinToString().orEmpty()}")
        sb.appendLine("  art=${artText(metadata)}")
        sb.appendLine(
            "  largeIcon=${snapshot?.largeIcon?.let { "${it.width}x${it.height}" }.orEmpty()}" +
                " notif=${snapshot?.id}:${snapshot?.postTime}"
        )
        sb.appendLine("  rating=${ratingText(metadata)}")
        sb.appendLine(
            "  custom=${playback?.customActions?.joinToString {
                "${it.name}|${it.action}|icon=${it.icon}|extras=${it.extras?.keySet()?.joinToString()}"
            }.orEmpty()}"
        )
        sb.appendLine("  playbackExtras=${playback?.extras?.keySet()?.joinToString().orEmpty()}")
        sb.appendLine(
            "  notifActions=${snapshot?.actions?.joinToString { "${it.title}[${it.semanticAction}]" }.orEmpty()}"
        )
    }

    private fun playbackStateName(state: Int?): String {
        return when (state) {
            PlaybackState.STATE_NONE -> "NONE"
            PlaybackState.STATE_STOPPED -> "STOPPED"
            PlaybackState.STATE_PAUSED -> "PAUSED"
            PlaybackState.STATE_PLAYING -> "PLAYING"
            PlaybackState.STATE_FAST_FORWARDING -> "FAST_FORWARDING"
            PlaybackState.STATE_REWINDING -> "REWINDING"
            PlaybackState.STATE_BUFFERING -> "BUFFERING"
            PlaybackState.STATE_ERROR -> "ERROR"
            PlaybackState.STATE_CONNECTING -> "CONNECTING"
            PlaybackState.STATE_SKIPPING_TO_PREVIOUS -> "SKIPPING_PREVIOUS"
            PlaybackState.STATE_SKIPPING_TO_NEXT -> "SKIPPING_NEXT"
            PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> "SKIPPING_QUEUE"
            else -> "-"
        }
    }

    private fun artText(metadata: MediaMetadata?): String {
        if (metadata == null) return "-"
        val keys = listOf(
            MediaMetadata.METADATA_KEY_ALBUM_ART,
            MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
            MediaMetadata.METADATA_KEY_ART,
            MediaMetadata.METADATA_KEY_ART_URI,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI
        )
        return keys.joinToString("; ") { key ->
            val bitmap = metadata.getBitmap(key)
            val value = when {
                bitmap != null -> "bitmap ${bitmap.width}x${bitmap.height}"
                else -> metadata.getString(key)
            }
            "$key=$value"
        }
    }

    private fun ratingText(metadata: MediaMetadata?): String {
        val rating = metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
            ?: metadata?.getRating(MediaMetadata.METADATA_KEY_RATING)
            ?: return "-"
        val value = when (rating.ratingStyle) {
            Rating.RATING_HEART -> "heart=${rating.hasHeart()}"
            Rating.RATING_THUMB_UP_DOWN -> "thumb=${rating.isThumbUp()}"
            else -> "style=${rating.ratingStyle}"
        }
        return "rated=${rating.isRated} $value"
    }
}
