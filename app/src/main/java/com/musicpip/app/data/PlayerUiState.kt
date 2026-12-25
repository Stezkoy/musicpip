package com.musicpip.app.data

import android.graphics.Bitmap
import android.graphics.drawable.Drawable

enum class LikeState {
    UNSUPPORTED,
    NOT_LIKED,
    LIKED
}

data class PlayerUiState(
    val hasNotificationAccess: Boolean = false,
    val mode: PlayerMode = PlayerMode.UNIVERSAL,
    val sourcePackage: String? = null,
    val headerTitle: String = "",
    val headerIcon: Drawable? = null,
    val headerIconMonochrome: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val artwork: Bitmap? = null,
    val artworkKey: String = "",
    val trackKey: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val canPlayPause: Boolean = false,
    val canSkipNext: Boolean = false,
    val canSkipPrevious: Boolean = false,
    val canOpenPlayer: Boolean = false,
    val likeState: LikeState = LikeState.UNSUPPORTED,
    val hasSession: Boolean = false,
    val emptyTitle: String = "",
    val emptySubtitle: String = "",
    val yandexInstalled: Boolean = false,
    val yandexRadioInstalled: Boolean = false,
    val kionInstalled: Boolean = false,
    val zvukInstalled: Boolean = false,
    val murglarInstalled: Boolean = false,
    val vkMusicInstalled: Boolean = false,
    val playingSourceLabel: String? = null
)
