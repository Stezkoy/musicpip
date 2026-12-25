package com.musicpip.app.data

import android.content.Context

data class AppSettings(
    val hideArtwork: Boolean = false,
    val hideProgress: Boolean = false,
    val showControls: Boolean = true,
    val blurStrength: Int = 50,
    val crossfadeMs: Int = CROSSFADE_DEFAULT,
    val backgroundDim: Int = 100,
    val backgroundLighten: Int = 100,
    val pillSizeDp: Int = 72,
    val likeSizeDp: Int = 48,
    val controlStyle: ControlStyle = ControlStyle.SOLID,
    val titleTextSizeSp: Int = 26,
    val artistTextSizeSp: Int = 16,
    val visualizerEnabled: Boolean = false,
    val visualizerRealSpectrum: Boolean = false,
    val visualizerStyle: VisualizerStyle = VisualizerStyle.SOLID,
    val visualizerColorMode: VisualizerColorMode = VisualizerColorMode.COVER,
    val visualizerMonoColor: Int = 0,
    val autoCheckUpdates: Boolean = true
) {
    companion object {
        const val BLUR_MIN = 0
        const val BLUR_MAX = 100
        const val BLUR_DEFAULT = 50

        const val CROSSFADE_MIN = 0
        const val CROSSFADE_MAX = 600
        const val CROSSFADE_DEFAULT = 200

        const val DIM_MIN = 0
        const val DIM_MAX = 100
        const val DIM_DEFAULT = 100

        const val LIGHTEN_MIN = 0
        const val LIGHTEN_MAX = 100
        const val LIGHTEN_DEFAULT = 100

        const val UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

        const val PILL_MIN = 56
        const val PILL_MAX = 122
        const val PILL_DEFAULT = 72

        const val LIKE_MIN = 32
        const val LIKE_MAX = 72
        const val LIKE_DEFAULT = 48

        const val TITLE_MIN = 10
        const val TITLE_MAX = 40
        const val TITLE_DEFAULT = 26

        const val ARTIST_MIN = 8
        const val ARTIST_MAX = 28
        const val ARTIST_DEFAULT = 16
    }
}

object SettingsStore {

    private const val PREFS = "musicpip"
    private const val KEY_HIDE_ARTWORK = "settings_hide_artwork"
    private const val KEY_HIDE_PROGRESS = "settings_hide_progress"
    private const val KEY_SHOW_CONTROLS = "settings_show_controls"
    private const val KEY_BLUR = "settings_blur"
    private const val KEY_CROSSFADE = "settings_crossfade"
    private const val KEY_DIM = "settings_dim"
    private const val KEY_LIGHTEN = "settings_lighten"
    private const val KEY_PILL_SIZE = "settings_pill_size"
    private const val LEGACY_KEY_PLAY_SIZE = "settings_play_size"
    private const val KEY_LIKE_SIZE = "settings_like_size"
    private const val KEY_CONTROL_STYLE = "settings_control_style"
    private const val KEY_TITLE_SIZE = "settings_title_size"
    private const val KEY_ARTIST_SIZE = "settings_artist_size"
    private const val KEY_VISUALIZER = "settings_visualizer"
    private const val KEY_VISUALIZER_REAL = "settings_visualizer_real"
    private const val KEY_VISUALIZER_STYLE = "settings_visualizer_style"
    private const val KEY_VISUALIZER_COLOR = "settings_visualizer_color"
    private const val KEY_VISUALIZER_MONO_COLOR = "settings_visualizer_mono_color"
    private const val KEY_AUTO_UPDATE = "settings_auto_update"
    private const val KEY_LAST_UPDATE_CHECK = "settings_last_update_check"

    fun read(context: Context): AppSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AppSettings(
            hideArtwork = prefs.getBoolean(KEY_HIDE_ARTWORK, false),
            hideProgress = prefs.getBoolean(KEY_HIDE_PROGRESS, false),
            showControls = prefs.getBoolean(KEY_SHOW_CONTROLS, true),
            blurStrength = prefs.getInt(KEY_BLUR, AppSettings.BLUR_DEFAULT)
                .coerceIn(AppSettings.BLUR_MIN, AppSettings.BLUR_MAX),
            crossfadeMs = prefs.getInt(KEY_CROSSFADE, AppSettings.CROSSFADE_DEFAULT)
                .coerceIn(AppSettings.CROSSFADE_MIN, AppSettings.CROSSFADE_MAX),
            backgroundDim = prefs.getInt(KEY_DIM, AppSettings.DIM_DEFAULT)
                .coerceIn(AppSettings.DIM_MIN, AppSettings.DIM_MAX),
            backgroundLighten = prefs.getInt(KEY_LIGHTEN, AppSettings.LIGHTEN_DEFAULT)
                .coerceIn(AppSettings.LIGHTEN_MIN, AppSettings.LIGHTEN_MAX),
            pillSizeDp = prefs.getInt(
                KEY_PILL_SIZE,
                prefs.getInt(LEGACY_KEY_PLAY_SIZE, AppSettings.PILL_DEFAULT)
            ).coerceIn(AppSettings.PILL_MIN, AppSettings.PILL_MAX),
            likeSizeDp = prefs.getInt(KEY_LIKE_SIZE, AppSettings.LIKE_DEFAULT)
                .coerceIn(AppSettings.LIKE_MIN, AppSettings.LIKE_MAX),
            controlStyle = ControlStyle.fromPref(
                prefs.getString(KEY_CONTROL_STYLE, null)
            ),
            titleTextSizeSp = prefs.getInt(KEY_TITLE_SIZE, AppSettings.TITLE_DEFAULT)
                .coerceIn(AppSettings.TITLE_MIN, AppSettings.TITLE_MAX),
            artistTextSizeSp = prefs.getInt(KEY_ARTIST_SIZE, AppSettings.ARTIST_DEFAULT)
                .coerceIn(AppSettings.ARTIST_MIN, AppSettings.ARTIST_MAX),
            visualizerEnabled = prefs.getBoolean(KEY_VISUALIZER, false),
            visualizerRealSpectrum = prefs.getBoolean(KEY_VISUALIZER_REAL, false),
            visualizerStyle = VisualizerStyle.fromPref(
                prefs.getString(KEY_VISUALIZER_STYLE, null)
            ),
            visualizerColorMode = VisualizerColorMode.fromPref(
                prefs.getString(KEY_VISUALIZER_COLOR, null)
            ),
            visualizerMonoColor = prefs.getInt(KEY_VISUALIZER_MONO_COLOR, 0),
            autoCheckUpdates = prefs.getBoolean(KEY_AUTO_UPDATE, true)
        )
    }

    fun lastUpdateCheck(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_UPDATE_CHECK, 0L)

    fun markUpdateChecked(context: Context, time: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_UPDATE_CHECK, time)
            .apply()
    }

    fun write(context: Context, settings: AppSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HIDE_ARTWORK, settings.hideArtwork)
            .putBoolean(KEY_HIDE_PROGRESS, settings.hideProgress)
            .putBoolean(KEY_SHOW_CONTROLS, settings.showControls)
            .putInt(KEY_BLUR, settings.blurStrength.coerceIn(AppSettings.BLUR_MIN, AppSettings.BLUR_MAX))
            .putInt(
                KEY_CROSSFADE,
                settings.crossfadeMs.coerceIn(AppSettings.CROSSFADE_MIN, AppSettings.CROSSFADE_MAX)
            )
            .putInt(KEY_DIM, settings.backgroundDim.coerceIn(AppSettings.DIM_MIN, AppSettings.DIM_MAX))
            .putInt(
                KEY_LIGHTEN,
                settings.backgroundLighten.coerceIn(AppSettings.LIGHTEN_MIN, AppSettings.LIGHTEN_MAX)
            )
            .putInt(
                KEY_PILL_SIZE,
                settings.pillSizeDp.coerceIn(AppSettings.PILL_MIN, AppSettings.PILL_MAX)
            )
            .putInt(
                KEY_LIKE_SIZE,
                settings.likeSizeDp.coerceIn(AppSettings.LIKE_MIN, AppSettings.LIKE_MAX)
            )
            .putString(KEY_CONTROL_STYLE, settings.controlStyle.prefValue)
            .putInt(
                KEY_TITLE_SIZE,
                settings.titleTextSizeSp.coerceIn(AppSettings.TITLE_MIN, AppSettings.TITLE_MAX)
            )
            .putInt(
                KEY_ARTIST_SIZE,
                settings.artistTextSizeSp.coerceIn(AppSettings.ARTIST_MIN, AppSettings.ARTIST_MAX)
            )
            .putBoolean(KEY_VISUALIZER, settings.visualizerEnabled)
            .putBoolean(KEY_VISUALIZER_REAL, settings.visualizerRealSpectrum)
            .putString(KEY_VISUALIZER_STYLE, settings.visualizerStyle.prefValue)
            .putString(KEY_VISUALIZER_COLOR, settings.visualizerColorMode.prefValue)
            .putInt(KEY_VISUALIZER_MONO_COLOR, settings.visualizerMonoColor)
            .putBoolean(KEY_AUTO_UPDATE, settings.autoCheckUpdates)
            .apply()
    }

    fun reset(context: Context) {
        write(context, AppSettings())
    }
}
