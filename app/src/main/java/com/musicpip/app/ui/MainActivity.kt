package com.musicpip.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.ListPopupWindow
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.palette.graphics.Palette
import com.musicpip.app.R
import com.musicpip.app.data.AppSettings
import com.musicpip.app.data.ControlStyle
import com.musicpip.app.data.LikeState
import com.musicpip.app.data.NotificationAccess
import com.musicpip.app.data.PlayerUiState
import com.musicpip.app.data.SettingsStore
import com.musicpip.app.data.UpdateCheckResult
import com.musicpip.app.data.UpdateChecker
import com.musicpip.app.data.UpdateInfo
import com.musicpip.app.data.VisualizerColorMode
import com.musicpip.app.databinding.ActivityMainBinding
import com.musicpip.app.util.BitmapUtils
import com.musicpip.app.util.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    companion object {
        private const val ARTWORK_WAIT_MS = 1_500L
        private const val VISUALIZER_BOTTOM_GAP_DP = 8
        private const val VISUALIZER_COMPACT_HEIGHT_DP = 56
        private const val REAL_SPECTRUM_TOAST_INTERVAL_MS = 30_000L
    }

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MainViewModel by viewModels()

    private var activeBackground: ImageView? = null
    private var backgroundGeneration = 0
    private var lastArtworkKey = ""
    private var lastArtwork: Bitmap? = null
    private var pendingArtworkTrackKey: String? = null
    private var overlayArtwork: Bitmap? = null
    private var artworkFadeGeneration = 0
    private val artworkTimeout = Runnable {
        val state = lastState ?: return@Runnable
        val pendingTrackKey = pendingArtworkTrackKey ?: return@Runnable
        if (state.trackKey == pendingTrackKey && state.artwork == null) {
            pendingArtworkTrackKey = null
            showPlaceholder()
        }
    }
    private var lastHeaderKey = ""
    private var lastPositionText = ""
    private var lastDurationText = ""
    private var lastControlsSignature = ""
    private var settings = AppSettings()
    private var lastState: PlayerUiState? = null
    private var pendingUpdateInfo: UpdateInfo? = null
    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var spectrumSource: AudioSpectrumSource? = null
    private var spectrumFallback = false
    private var wasVisualizerPlaying = false
    private var lastRealSpectrumToastAt = 0L
    private var paletteArtworkKey = ""
    private var coverPalette: IntArray? = null
    private var paletteGeneration = 0
    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore.read(this)
        setupSystemBars()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        activeBackground = binding.backgroundB
        binding.visualizerView.setSimulated(true)

        applySettingsToUi()
        applyInsets()
        setupClickListeners()
        setupArtworkGestures()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { render(it) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.start()
    }

    override fun onResume() {
        super.onResume()
        val latestSettings = SettingsStore.read(this)
        val settingsChanged = latestSettings != settings
        if (settingsChanged) {
            settings = latestSettings
            applySettingsToUi()
        }
        spectrumFallback = false
        if (settingsChanged) {
            lastState?.let { state ->
                resetArtworkTransition(clearArt = false)
                render(state)
            }
        } else {
            lastState?.let { updateVisualizer(it) }
        }
        viewModel.refreshAccess()
        showPendingUpdateIfResumed()
        maybeAutoCheckUpdates()
    }

    override fun onStop() {
        viewModel.stop()
        stopSpectrumSource()
        if (::binding.isInitialized) {
            binding.visualizerView.setPlaying(false)
        }
        super.onStop()
    }

    override fun onDestroy() {
        stopSpectrumSource()
        if (::binding.isInitialized) {
            binding.artworkView.removeCallbacks(artworkTimeout)
        }
        super.onDestroy()
    }

    private fun maybeAutoCheckUpdates() {
        if (!settings.autoCheckUpdates) return
        val now = System.currentTimeMillis()
        if (now - SettingsStore.lastUpdateCheck(this) < AppSettings.UPDATE_CHECK_INTERVAL_MS) {
            return
        }
        SettingsStore.markUpdateChecked(this, now)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { UpdateChecker.check() }
            if (result is UpdateCheckResult.Available) {
                pendingUpdateInfo = result.info
                showPendingUpdateIfResumed()
            }
        }
    }

    private fun showPendingUpdateIfResumed() {
        val info = pendingUpdateInfo ?: return
        if (isFinishing || isDestroyed) return
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        pendingUpdateInfo = null
        showUpdateDialog(info)
    }

    private fun setupClickListeners() {
        binding.playerSelector.setOnClickListener { showPlayerPopup() }
        binding.likeButton.setOnClickListener { viewModel.toggleLike() }
        binding.playPauseButton.setOnClickListener { viewModel.playPause() }
        binding.previousButton.setOnClickListener { viewModel.previous() }
        binding.nextButton.setOnClickListener { viewModel.next() }
        binding.permissionButton.setOnClickListener { openNotificationAccessSettings() }
        binding.openPlayerButton.setOnClickListener {
            if (!viewModel.openSelectedPlayer()) {
                Toast.makeText(this, R.string.open_player_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupArtworkGestures() {
        binding.artArea.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    swipeStartX = event.x
                    swipeStartY = event.y
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - swipeStartX
                    val dy = event.y - swipeStartY
                    if (abs(dx) >= dp(56) && abs(dx) > abs(dy) * 1.5f) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        if (dx < 0) {
                            viewModel.next()
                        } else {
                            viewModel.previous()
                        }
                    } else if (abs(dx) < dp(12) && abs(dy) < dp(12)) {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        viewModel.playPause()
                    }
                    true
                }
                else -> true
            }
        }
    }

    private fun applySettingsToUi() {
        val backgroundAdjust = if (isNightTheme()) {
            settings.backgroundDim
        } else {
            settings.backgroundLighten
        }
        binding.scrim.alpha = backgroundAdjust / 100f
        binding.squareArt.isVisible = !settings.hideArtwork
        binding.visualizerView.setStyle(settings.visualizerStyle)
        applyVisualizerColors()
        updateContentPadding()

        val likeSize = dp(settings.likeSizeDp)
        val topHeight = max(dp(48), likeSize)
        binding.topRow.updateLayoutParams { height = topHeight }
        binding.playerSelector.updateLayoutParams { height = topHeight }
        binding.likeButton.updateLayoutParams {
            width = likeSize
            height = likeSize
        }
        val likeIcon = (likeSize * 0.58f).roundToInt()
        val likePadding = ((likeSize - likeIcon) / 2).coerceAtLeast(0)
        binding.likeButton.setPadding(likePadding, likePadding, likePadding, likePadding)

        applyControlsStyle(settings)

        val titleSize = settings.titleTextSizeSp
            .coerceIn(AppSettings.TITLE_MIN, AppSettings.TITLE_MAX)
        if (titleSize <= AppSettings.TITLE_MIN) {
            TextViewCompat.setAutoSizeTextTypeWithDefaults(
                binding.trackTitle,
                TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE
            )
            binding.trackTitle.setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                titleSize.toFloat()
            )
        } else {
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                binding.trackTitle,
                AppSettings.TITLE_MIN,
                titleSize,
                1,
                TypedValue.COMPLEX_UNIT_SP
            )
        }
        binding.trackArtist.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            settings.artistTextSizeSp.toFloat()
        )

        val artistGap = (settings.titleTextSizeSp + settings.artistTextSizeSp) / 16
        binding.trackArtist.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            topMargin = dp(artistGap.coerceIn(1, 4))
        }
        val progressGap = (max(
            settings.titleTextSizeSp,
            settings.artistTextSizeSp
        ) * 0.45f).roundToInt().coerceIn(4, 16)
        binding.progressRow.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            topMargin = dp(progressGap)
        }
    }

    private fun applyControlsStyle(settings: AppSettings) {
        val size = dp(settings.pillSizeDp)
        val style = settings.controlStyle
        val playSize = when (style) {
            ControlStyle.FLAT -> (size * 0.72f).roundToInt()
            else -> (size * 0.68f).roundToInt()
        }
        val skipZone = (size * when (style) {
            ControlStyle.PILL -> 0.90f
            ControlStyle.TONAL -> 0.62f
            ControlStyle.SQUIRCLE -> 0.58f
            ControlStyle.SOLID, ControlStyle.FLAT -> 0.55f
        }).roundToInt()
        val skipIcon = (size * when (style) {
            ControlStyle.FLAT -> 0.34f
            else -> 0.28f
        }).roundToInt()
        val playIcon = (playSize * if (style == ControlStyle.FLAT) 0.62f else 0.44f)
            .roundToInt()
        val playMargin = (size * when (style) {
            ControlStyle.PILL -> 0.08f
            ControlStyle.SOLID -> 0.12f
            ControlStyle.TONAL, ControlStyle.SQUIRCLE -> 0.06f
            ControlStyle.FLAT -> 0.12f
        }).roundToInt()

        binding.controlsRow.updateLayoutParams {
            height = size + dp(8)
        }
        updateVisualizerLayout()
        val screenWidthDp = resources.configuration.screenWidthDp.takeIf { it > 0 }
            ?: (resources.displayMetrics.widthPixels / resources.displayMetrics.density)
                .roundToInt()
        val horizontal = binding.contentContainer.orientation == LinearLayout.HORIZONTAL
        val maxPillWidthDp = if (horizontal) {
            (screenWidthDp * 0.48f - 24f).roundToInt()
        } else {
            screenWidthDp - 32
        }
        val maxPillWidth = dp(maxPillWidthDp.coerceAtLeast(200))
        binding.controlsPill.updateLayoutParams {
            width = if (style == ControlStyle.PILL) {
                min((size * 3.4f).roundToInt(), maxPillWidth)
            } else {
                ViewGroup.LayoutParams.WRAP_CONTENT
            }
            height = size
        }
        binding.controlsPill.background = if (style == ControlStyle.PILL) {
            roundedBackground(R.color.capsule_background, size / 2f)
        } else {
            null
        }

        binding.playPauseButton.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            width = playSize
            height = playSize
            marginStart = playMargin
            marginEnd = playMargin
        }
        binding.playPauseIcon.updateLayoutParams {
            width = playIcon
            height = playIcon
        }

        val roundSkips = style == ControlStyle.TONAL || style == ControlStyle.SQUIRCLE
        val skipHeight = if (roundSkips) skipZone else size
        val skipPaddingH = ((skipZone - skipIcon) / 2).coerceAtLeast(0)
        val skipPaddingV = ((skipHeight - skipIcon) / 2).coerceAtLeast(0)
        listOf(binding.previousButton, binding.nextButton).forEach { button ->
            button.updateLayoutParams {
                width = skipZone
                height = skipHeight
            }
            button.setPadding(skipPaddingH, skipPaddingV, skipPaddingH, skipPaddingV)
        }

        when (style) {
            ControlStyle.SOLID, ControlStyle.PILL -> {
                binding.playPauseButton.background = ContextCompat.getDrawable(
                    this,
                    R.drawable.bg_play_filled
                )
                binding.playPauseIcon.imageTintList = tint(R.color.accent_on_primary)
                setSkipRipple()
            }
            ControlStyle.TONAL -> {
                binding.playPauseButton.background = roundedBackground(
                    R.color.control_tonal_strong,
                    oval = true
                )
                binding.playPauseIcon.imageTintList = tint(R.color.screen_primary)
                setSkipBackgrounds(oval = true, radius = 0f)
            }
            ControlStyle.SQUIRCLE -> {
                binding.playPauseButton.background = roundedBackground(
                    R.color.control_tonal_strong,
                    cornerRadius = playSize * 0.32f
                )
                binding.playPauseIcon.imageTintList = tint(R.color.screen_primary)
                setSkipBackgrounds(oval = false, radius = skipZone * 0.30f)
            }
            ControlStyle.FLAT -> {
                binding.playPauseButton.background = selectableBorderless()
                binding.playPauseIcon.imageTintList = tint(R.color.screen_primary)
                setSkipRipple()
            }
        }
    }

    private fun roundedBackground(
        fillRes: Int,
        cornerRadius: Float = 0f,
        oval: Boolean = false
    ): GradientDrawable = GradientDrawable().apply {
        shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
        if (!oval) this.cornerRadius = cornerRadius
        setColor(ContextCompat.getColor(this@MainActivity, fillRes))
        setStroke(dp(1), ContextCompat.getColor(this@MainActivity, R.color.popup_stroke))
    }

    private fun setSkipBackgrounds(oval: Boolean, radius: Float) {
        listOf(binding.previousButton, binding.nextButton).forEach { button ->
            button.background = roundedBackground(
                R.color.capsule_background,
                cornerRadius = radius,
                oval = oval
            )
        }
    }

    private fun setSkipRipple() {
        listOf(binding.previousButton, binding.nextButton).forEach { button ->
            button.background = selectableBorderless()
        }
    }

    private fun selectableBorderless(): Drawable? {
        val value = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true)
        return if (value.resourceId != 0) {
            ContextCompat.getDrawable(this, value.resourceId)
        } else {
            null
        }
    }

    private fun tint(colorRes: Int): ColorStateList =
        ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            insetLeft = bars.left
            insetTop = bars.top
            insetRight = bars.right
            insetBottom = bars.bottom
            updateVisualizerLayout()
            updateContentPadding()
            binding.permissionContainer.setPadding(
                dp(24) + bars.left,
                dp(24) + bars.top,
                dp(24) + bars.right,
                dp(24) + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun updateContentPadding() {
        val extra = if (binding.visualizerView.isVisible && !settings.showControls) {
            dp(VISUALIZER_COMPACT_HEIGHT_DP) + dp(VISUALIZER_BOTTOM_GAP_DP)
        } else {
            0
        }
        binding.contentContainer.setPadding(
            dp(16) + insetLeft,
            dp(8) + insetTop,
            dp(16) + insetRight,
            dp(8) + insetBottom + extra
        )
    }

    private fun updateVisualizerLayout() {
        val height = if (settings.showControls) {
            val controlsHeight = dp(settings.pillSizeDp) + dp(8)
            controlsHeight + dp(VISUALIZER_BOTTOM_GAP_DP) + insetBottom
        } else {
            dp(VISUALIZER_COMPACT_HEIGHT_DP) + insetBottom
        }
        binding.visualizerView.updateLayoutParams { this.height = height }
        binding.visualizerView.setPadding(0, 0, 0, insetBottom)
    }

    private fun render(state: PlayerUiState) {
        lastState = state
        val hasAccess = state.hasNotificationAccess
        binding.contentContainer.isVisible = hasAccess
        binding.permissionContainer.isVisible = !hasAccess

        if (!hasAccess) {
            binding.visualizerView.isVisible = false
            wasVisualizerPlaying = false
            stopSpectrumSource()
            updateContentPadding()
            resetArtworkTransition()
            clearBackground(0)
            return
        }

        updateHeader(state)
        updateLike(state)
        updateTrackText(state)
        updateOpenPlayer(state)
        updateArtworkIfNeeded(state)
        updateProgress(state)
        updateControls(state)
        updateVisualizer(state)
    }

    private fun updateHeader(state: PlayerUiState) {
        val key = buildString {
            append(state.mode.prefValue).append('|')
            append(state.sourcePackage).append('|')
            append(state.headerTitle).append('|')
            append(state.yandexInstalled).append('|')
            append(state.headerIconMonochrome)
        }
        if (key == lastHeaderKey) return
        lastHeaderKey = key
        binding.playerName.text = state.headerTitle
        val icon = state.headerIcon
        if (icon == null) {
            binding.playerIcon.setImageResource(R.drawable.ic_universal)
            binding.playerIcon.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.screen_primary)
            )
        } else {
            binding.playerIcon.setImageDrawable(icon)
            binding.playerIcon.imageTintList = if (state.headerIconMonochrome) {
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.screen_primary))
            } else {
                null
            }
        }
    }

    private fun updateLike(state: PlayerUiState) {
        val visible = state.hasSession && state.likeState != LikeState.UNSUPPORTED
        binding.likeButton.isVisible = visible
        if (!visible) return
        val liked = state.likeState == LikeState.LIKED
        binding.likeButton.setImageResource(
            if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart_outline
        )
        val tint = ContextCompat.getColor(
            this,
            if (liked) R.color.heart_liked else R.color.screen_primary
        )
        binding.likeButton.imageTintList = ColorStateList.valueOf(tint)
        binding.likeButton.contentDescription =
            getString(if (liked) R.string.unlike else R.string.like)
    }

    private fun updateTrackText(state: PlayerUiState) {
        val title = if (state.hasSession) state.title else state.emptyTitle
        val artist = if (state.hasSession) state.artist else state.emptySubtitle

        if (binding.trackTitle.text?.toString() != title) {
            binding.trackTitle.animate().cancel()
            binding.trackTitle.alpha = 0f
            binding.trackTitle.text = title
            binding.trackTitle.animate().alpha(1f).setDuration(180L).start()
        }

        val artistVisible = artist.isNotBlank()
        if (binding.trackArtist.isVisible != artistVisible) {
            binding.trackArtist.isVisible = artistVisible
        }
        if (artistVisible) {
            if (binding.trackArtist.text?.toString() != artist) {
                binding.trackArtist.animate().cancel()
                binding.trackArtist.alpha = 0f
                binding.trackArtist.text = artist
                binding.trackArtist.animate().alpha(1f).setDuration(180L).start()
            }
        } else if (binding.trackArtist.text?.isNotEmpty() == true) {
            binding.trackArtist.text = ""
        }
    }

    private fun updateOpenPlayer(state: PlayerUiState) {
        binding.openPlayerButton.isVisible = !state.hasSession && state.canOpenPlayer
    }

    private fun updateArtworkIfNeeded(state: PlayerUiState) {
        if (state.artworkKey == lastArtworkKey) return
        lastArtworkKey = state.artworkKey

        val bitmap = state.artwork
        if (bitmap != null) {
            pendingArtworkTrackKey = null
            binding.artworkView.removeCallbacks(artworkTimeout)
            if (bitmap === lastArtwork) return
            lastArtwork = bitmap
            if (settings.visualizerColorMode == VisualizerColorMode.COVER) {
                extractCoverPalette(bitmap, state.artworkKey)
            }
            crossfadeArtwork(bitmap)
            return
        }

        if (state.hasSession && lastArtwork != null) {
            if (pendingArtworkTrackKey != state.trackKey) {
                scheduleArtworkTimeout(state.trackKey)
            }
            return
        }

        pendingArtworkTrackKey = null
        binding.artworkView.removeCallbacks(artworkTimeout)
        lastArtwork = null
        showPlaceholder()
    }

    private fun scheduleArtworkTimeout(trackKey: String) {
        pendingArtworkTrackKey = trackKey
        binding.artworkView.removeCallbacks(artworkTimeout)
        binding.artworkView.postDelayed(artworkTimeout, ARTWORK_WAIT_MS)
    }

    private fun artworkFadeDuration(): Int =
        settings.crossfadeMs.coerceIn(AppSettings.CROSSFADE_MIN, AppSettings.CROSSFADE_MAX)

    private fun crossfadeArtwork(bitmap: Bitmap) {
        binding.artworkView.animate().cancel()
        binding.artworkView.alpha = 1f
        commitOverlayToBase()
        binding.artPlaceholderIcon.isVisible = false
        val generation = ++artworkFadeGeneration
        overlayArtwork = bitmap
        binding.artworkOverlay.setImageBitmap(bitmap)
        binding.artworkOverlay.alpha = 0f
        binding.artworkOverlay.isVisible = true
        val duration = artworkFadeDuration()
        prepareBackground(bitmap) { background ->
            if (generation != artworkFadeGeneration) return@prepareBackground
            if (duration <= 0) {
                finishArtworkCrossfade(bitmap)
                crossfadeBackground(background, 0)
                return@prepareBackground
            }
            binding.artworkOverlay.animate()
                .alpha(1f)
                .setDuration(duration.toLong())
                .withEndAction {
                    if (generation != artworkFadeGeneration) return@withEndAction
                    finishArtworkCrossfade(bitmap)
                }
                .start()
            crossfadeBackground(background, duration)
        }
    }

    private fun finishArtworkCrossfade(bitmap: Bitmap) {
        binding.artworkView.setImageBitmap(bitmap)
        binding.artworkView.alpha = 1f
        binding.artworkOverlay.isVisible = false
        binding.artworkOverlay.alpha = 0f
        binding.artworkOverlay.setImageDrawable(null)
        overlayArtwork = null
    }

    private fun commitOverlayToBase() {
        val pending = overlayArtwork
        binding.artworkOverlay.animate().cancel()
        if (pending != null &&
            binding.artworkOverlay.isVisible &&
            binding.artworkOverlay.alpha > 0f
        ) {
            binding.artworkView.setImageBitmap(pending)
            binding.artworkView.alpha = 1f
        }
        binding.artworkOverlay.isVisible = false
        binding.artworkOverlay.alpha = 0f
        binding.artworkOverlay.setImageDrawable(null)
        overlayArtwork = null
    }

    private fun showPlaceholder(fade: Boolean = true) {
        binding.artworkView.removeCallbacks(artworkTimeout)
        pendingArtworkTrackKey = null
        commitOverlayToBase()
        artworkFadeGeneration++
        binding.artworkView.animate().cancel()
        binding.artPlaceholderIcon.isVisible = true
        val hadArtwork = lastArtwork != null || binding.artworkView.drawable != null
        val duration = artworkFadeDuration()
        lastArtwork = null
        if (fade && hadArtwork && duration > 0) {
            binding.artworkView.animate()
                .alpha(0f)
                .setDuration(duration.toLong())
                .withEndAction {
                    if (lastArtwork == null) {
                        binding.artworkView.setImageDrawable(null)
                        binding.artworkView.alpha = 1f
                    }
                }
                .start()
            clearBackground(duration)
        } else {
            binding.artworkView.setImageDrawable(null)
            binding.artworkView.alpha = 1f
            clearBackground(0)
        }
    }

    private fun resetArtworkTransition(clearArt: Boolean = true) {
        binding.artworkView.removeCallbacks(artworkTimeout)
        pendingArtworkTrackKey = null
        artworkFadeGeneration++
        binding.artworkView.animate().cancel()
        binding.artworkOverlay.animate().cancel()
        binding.artworkOverlay.isVisible = false
        binding.artworkOverlay.alpha = 0f
        binding.artworkOverlay.setImageDrawable(null)
        overlayArtwork = null
        if (clearArt) {
            binding.artworkView.setImageDrawable(null)
            binding.artworkView.alpha = 1f
            binding.artPlaceholderIcon.isVisible = true
        }
        lastArtworkKey = ""
        lastArtwork = null
    }

    private fun prepareBackground(bitmap: Bitmap, onReady: (Bitmap) -> Unit) {
        backgroundGeneration++
        val generation = backgroundGeneration
        val strength = settings.blurStrength.coerceIn(AppSettings.BLUR_MIN, AppSettings.BLUR_MAX)
        if (strength == 0) {
            onReady(bitmap)
            return
        }
        val radius = (strength * 75 / 100).coerceAtLeast(1)
        val passes = (2 + strength / 50).coerceIn(2, 4)
        lifecycleScope.launch {
            val blurred = withContext(Dispatchers.Default) {
                BitmapUtils.blur(bitmap, 768, radius, passes)
            }
            if (generation != backgroundGeneration) {
                blurred.recycle()
                return@launch
            }
            onReady(blurred)
        }
    }

    private fun crossfadeBackground(bitmap: Bitmap, durationMs: Int) {
        val current = activeBackground
        val next = if (current === binding.backgroundA) {
            binding.backgroundB
        } else {
            binding.backgroundA
        }
        next.animate().cancel()
        current?.animate()?.cancel()
        next.setImageBitmap(bitmap)
        if (durationMs <= 0) {
            next.alpha = 1f
            current?.alpha = 0f
        } else {
            next.alpha = 0f
            next.animate().alpha(1f).setDuration(durationMs.toLong()).start()
            current?.animate()?.alpha(0f)?.setDuration(durationMs.toLong())?.start()
        }
        activeBackground = next
    }

    private fun clearBackground(durationMs: Int) {
        backgroundGeneration++
        binding.backgroundA.animate().cancel()
        binding.backgroundB.animate().cancel()
        if (durationMs <= 0) {
            binding.backgroundA.alpha = 0f
            binding.backgroundB.alpha = 0f
        } else {
            binding.backgroundA.animate().alpha(0f).setDuration(durationMs.toLong()).start()
            binding.backgroundB.animate().alpha(0f).setDuration(durationMs.toLong()).start()
        }
        activeBackground = null
    }

    private fun updateProgress(state: PlayerUiState) {
        val visible = state.hasSession && state.durationMs > 0L && !settings.hideProgress
        binding.progressRow.isVisible = visible
        if (!visible) return

        val duration = state.durationMs
        val position = state.positionMs.coerceIn(0L, duration)
        val progress = ((position.toDouble() / duration.toDouble()) * 1000.0)
            .toInt()
            .coerceIn(0, 1000)
        if (binding.progressBar.progress != progress) {
            binding.progressBar.progress = progress
        }

        val positionText = TimeUtils.format(position)
        if (lastPositionText != positionText) {
            lastPositionText = positionText
            binding.positionTime.text = positionText
        }
        val durationText = TimeUtils.format(duration)
        if (lastDurationText != durationText) {
            lastDurationText = durationText
            binding.durationTime.text = durationText
        }
    }

    private fun updateControls(state: PlayerUiState) {
        val hasSession = state.hasSession
        binding.controlsRow.isVisible = hasSession && settings.showControls
        val canPlay = hasSession && state.canPlayPause
        val canPrevious = hasSession && state.canSkipPrevious
        val canNext = hasSession && state.canSkipNext

        binding.playPauseButton.isEnabled = canPlay
        binding.playPauseButton.alpha = if (canPlay) 1f else 0.35f
        binding.previousButton.isEnabled = canPrevious
        binding.previousButton.alpha = if (canPrevious) 0.9f else 0.35f
        binding.nextButton.isEnabled = canNext
        binding.nextButton.alpha = if (canNext) 0.9f else 0.35f

        val playIcon = if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        val playDescription = getString(if (state.isPlaying) R.string.pause else R.string.play)
        val signature = "$playIcon|$playDescription|$canPlay|$canPrevious|$canNext"
        if (signature != lastControlsSignature) {
            lastControlsSignature = signature
            binding.playPauseIcon.setImageResource(playIcon)
            binding.playPauseButton.contentDescription = playDescription
        }
    }

    private fun updateVisualizer(state: PlayerUiState) {
        val visible = settings.visualizerEnabled && state.hasSession
        if (binding.visualizerView.isVisible != visible) {
            binding.visualizerView.isVisible = visible
            updateVisualizerLayout()
            updateContentPadding()
        }
        if (!visible) {
            wasVisualizerPlaying = false
            binding.visualizerView.setPlaying(false)
            stopSpectrumSource()
            return
        }
        if (state.isPlaying && !wasVisualizerPlaying) {
            spectrumFallback = false
        }
        wasVisualizerPlaying = state.isPlaying
        binding.visualizerView.setPlaying(state.isPlaying)
        if (!state.isPlaying) {
            stopSpectrumSource()
            return
        }
        updateSpectrumSource(true)
    }

    private fun updateSpectrumSource(playing: Boolean) {
        val useReal = settings.visualizerRealSpectrum &&
            !spectrumFallback &&
            hasRecordAudioPermission()
        if (!useReal) {
            stopSpectrumSource()
            binding.visualizerView.setSimulated(true)
            return
        }
        if (spectrumSource == null) {
            val source = AudioSpectrumSource(
                this,
                VisualizerView.BAR_COUNT,
                { levels -> binding.visualizerView.setRealLevels(levels) },
                {
                    spectrumFallback = true
                    binding.visualizerView.setSimulated(true)
                    stopSpectrumSource()
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastRealSpectrumToastAt >= REAL_SPECTRUM_TOAST_INTERVAL_MS) {
                        lastRealSpectrumToastAt = now
                        Toast.makeText(
                            this@MainActivity,
                            R.string.visualizer_real_unavailable,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )
            spectrumSource = source
            source.start()
        }
        spectrumSource?.setPlaying(playing)
    }

    private fun stopSpectrumSource() {
        spectrumSource?.stop()
        spectrumSource = null
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    private fun applyVisualizerColors() {
        val colors = when (settings.visualizerColorMode) {
            VisualizerColorMode.COVER -> coverPalette ?: spectrumColors()
            VisualizerColorMode.SPECTRUM -> spectrumColors()
            VisualizerColorMode.MONO -> monoColors()
        }
        binding.visualizerView.setColors(colors)
        if (settings.visualizerColorMode == VisualizerColorMode.COVER) {
            val state = lastState
            val bitmap = state?.artwork
            if (bitmap != null && state.artworkKey != paletteArtworkKey) {
                extractCoverPalette(bitmap, state.artworkKey)
            }
        }
    }

    private fun spectrumColors(): IntArray = intArrayOf(
        0xFFFF3B30.toInt(),
        0xFFFFD60A.toInt(),
        0xFF34C759.toInt()
    )

    private fun monoColors(): IntArray {
        val base = settings.visualizerMonoColor.takeIf { it != 0 }
            ?: ContextCompat.getColor(this, R.color.accent_primary)
        return intArrayOf(withAlpha(base, 0x55), base, withAlpha(base, 0xFF))
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

    private fun extractCoverPalette(bitmap: Bitmap, artworkKey: String) {
        if (artworkKey == paletteArtworkKey) return
        paletteArtworkKey = artworkKey
        val generation = ++paletteGeneration
        lifecycleScope.launch {
            val colors = withContext(Dispatchers.Default) { coverPaletteColors(bitmap) }
            if (generation != paletteGeneration) return@launch
            coverPalette = colors
            if (settings.visualizerColorMode == VisualizerColorMode.COVER) {
                applyVisualizerColors()
            }
        }
    }

    private fun coverPaletteColors(bitmap: Bitmap): IntArray {
        val palette = Palette.from(bitmap).clearFilters().generate()
        val swatches = listOfNotNull(
            palette.vibrantSwatch,
            palette.lightVibrantSwatch,
            palette.darkVibrantSwatch,
            palette.mutedSwatch,
            palette.dominantSwatch
        )
        val colors = LinkedHashSet<Int>()
        for (swatch in swatches) {
            val rgb = swatch.rgb
            if (!isUsableCoverColor(rgb)) continue
            colors.add(rgb)
            if (colors.size >= 3) break
        }
        val selected = colors.toIntArray()
        if (selected.isEmpty()) return spectrumColors()
        val result = if (selected.size == 1) {
            expandPalette(selected[0])
        } else if (selected.size == 2) {
            val hsv = FloatArray(3)
            Color.colorToHSV(selected[1], hsv)
            hsv[2] = (hsv[2] * 1.25f).coerceIn(0f, 1f)
            intArrayOf(selected[0], selected[1], Color.HSVToColor(hsv))
        } else {
            selected
        }
        val usable = result.filter { isUsableCoverColor(it) }.distinct().toIntArray()
        return if (usable.size >= 2) usable else spectrumColors()
    }

    private fun isUsableCoverColor(color: Int): Boolean {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        val value = hsv[2]
        val saturation = hsv[1]
        if (value < 0.12f) return false
        if (saturation < 0.12f) return false
        if (value > 0.92f && saturation < 0.22f) return false
        return true
    }

    private fun expandPalette(base: Int): IntArray {
        val hsv = FloatArray(3)
        Color.colorToHSV(base, hsv)
        val dark = hsv.copyOf().also {
            it[2] = (it[2] * 0.65f).coerceIn(0f, 1f)
        }
        val light = hsv.copyOf().also {
            it[2] = (it[2] * 1.25f).coerceIn(0f, 1f)
            it[1] = (it[1] * 0.85f).coerceIn(0f, 1f)
        }
        return intArrayOf(Color.HSVToColor(dark), base, Color.HSVToColor(light))
    }

    private fun showPlayerPopup() {
        val options = viewModel.playerOptions()
        if (options.isEmpty()) return

        val adapter = PlayerOptionsAdapter(this, options)
        val popup = ListPopupWindow(this)
        popup.anchorView = binding.playerSelector
        popup.setAdapter(adapter)
        val availableWidth = binding.root.width - dp(24)
        val width = min(dp(280), availableWidth).coerceAtLeast(dp(200))
        popup.setWidth(width)
        popup.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT)
        popup.setModal(true)
        popup.setBackgroundDrawable(ContextCompat.getDrawable(this, R.drawable.bg_popup))
        popup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED)
        popup.setDropDownGravity(Gravity.START)
        popup.setVerticalOffset(dp(2))
        popup.setOnItemClickListener { _, _, position, _ ->
            val option = options.getOrNull(position)
            popup.dismiss()
            if (option != null) {
                if (option.id == "settings") {
                    startActivity(Intent(this, SettingsActivity::class.java))
                } else {
                    viewModel.setMode(option.id)
                }
            }
        }
        popup.show()
    }

    private fun openNotificationAccessSettings() {
        try {
            startActivity(NotificationAccess.settingsIntent())
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Exception) {
                // Nothing else we can do here.
            }
            Toast.makeText(this, R.string.permission_open_error, Toast.LENGTH_LONG).show()
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
