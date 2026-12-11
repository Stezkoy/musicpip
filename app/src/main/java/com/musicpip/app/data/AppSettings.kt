package com.musicpip.app.data

import android.content.Context

data class AppSettings(
    val hideArtwork: Boolean = false,
    val blurStrength: Int = 50,
    val backgroundDim: Int = 100,
    val playPauseSizeDp: Int = 72,
    val skipSizeDp: Int = 60,
    val likeSizeDp: Int = 48,
    val titleTextSizeSp: Int = 26,
    val artistTextSizeSp: Int = 16
) {
    companion object {
        const val BLUR_MIN = 0
        const val BLUR_MAX = 100
        const val BLUR_DEFAULT = 50

        const val DIM_MIN = 0
        const val DIM_MAX = 100
        const val DIM_DEFAULT = 100

        const val PLAY_MIN = 48
        const val PLAY_MAX = 112
        const val PLAY_DEFAULT = 72

        const val SKIP_MIN = 36
        const val SKIP_MAX = 88
        const val SKIP_DEFAULT = 60

        const val LIKE_MIN = 32
        const val LIKE_MAX = 72
        const val LIKE_DEFAULT = 48

        const val TITLE_MIN = 16
        const val TITLE_MAX = 40
        const val TITLE_DEFAULT = 26

        const val ARTIST_MIN = 10
        const val ARTIST_MAX = 28
        const val ARTIST_DEFAULT = 16
    }
}

object SettingsStore {

    private const val PREFS = "musicpip"
    private const val KEY_HIDE_ARTWORK = "settings_hide_artwork"
    private const val KEY_BLUR = "settings_blur"
    private const val KEY_DIM = "settings_dim"
    private const val KEY_PLAY_SIZE = "settings_play_size"
    private const val KEY_SKIP_SIZE = "settings_skip_size"
    private const val KEY_LIKE_SIZE = "settings_like_size"
    private const val KEY_TITLE_SIZE = "settings_title_size"
    private const val KEY_ARTIST_SIZE = "settings_artist_size"

    fun read(context: Context): AppSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AppSettings(
            hideArtwork = prefs.getBoolean(KEY_HIDE_ARTWORK, false),
            blurStrength = prefs.getInt(KEY_BLUR, AppSettings.BLUR_DEFAULT)
                .coerceIn(AppSettings.BLUR_MIN, AppSettings.BLUR_MAX),
            backgroundDim = prefs.getInt(KEY_DIM, AppSettings.DIM_DEFAULT)
                .coerceIn(AppSettings.DIM_MIN, AppSettings.DIM_MAX),
            playPauseSizeDp = prefs.getInt(KEY_PLAY_SIZE, AppSettings.PLAY_DEFAULT)
                .coerceIn(AppSettings.PLAY_MIN, AppSettings.PLAY_MAX),
            skipSizeDp = prefs.getInt(KEY_SKIP_SIZE, AppSettings.SKIP_DEFAULT)
                .coerceIn(AppSettings.SKIP_MIN, AppSettings.SKIP_MAX),
            likeSizeDp = prefs.getInt(KEY_LIKE_SIZE, AppSettings.LIKE_DEFAULT)
                .coerceIn(AppSettings.LIKE_MIN, AppSettings.LIKE_MAX),
            titleTextSizeSp = prefs.getInt(KEY_TITLE_SIZE, AppSettings.TITLE_DEFAULT)
                .coerceIn(AppSettings.TITLE_MIN, AppSettings.TITLE_MAX),
            artistTextSizeSp = prefs.getInt(KEY_ARTIST_SIZE, AppSettings.ARTIST_DEFAULT)
                .coerceIn(AppSettings.ARTIST_MIN, AppSettings.ARTIST_MAX)
        )
    }

    fun write(context: Context, settings: AppSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HIDE_ARTWORK, settings.hideArtwork)
            .putInt(KEY_BLUR, settings.blurStrength.coerceIn(AppSettings.BLUR_MIN, AppSettings.BLUR_MAX))
            .putInt(KEY_DIM, settings.backgroundDim.coerceIn(AppSettings.DIM_MIN, AppSettings.DIM_MAX))
            .putInt(
                KEY_PLAY_SIZE,
                settings.playPauseSizeDp.coerceIn(AppSettings.PLAY_MIN, AppSettings.PLAY_MAX)
            )
            .putInt(
                KEY_SKIP_SIZE,
                settings.skipSizeDp.coerceIn(AppSettings.SKIP_MIN, AppSettings.SKIP_MAX)
            )
            .putInt(
                KEY_LIKE_SIZE,
                settings.likeSizeDp.coerceIn(AppSettings.LIKE_MIN, AppSettings.LIKE_MAX)
            )
            .putInt(
                KEY_TITLE_SIZE,
                settings.titleTextSizeSp.coerceIn(AppSettings.TITLE_MIN, AppSettings.TITLE_MAX)
            )
            .putInt(
                KEY_ARTIST_SIZE,
                settings.artistTextSizeSp.coerceIn(AppSettings.ARTIST_MIN, AppSettings.ARTIST_MAX)
            )
            .apply()
    }

    fun reset(context: Context) {
        write(context, AppSettings())
    }
}
