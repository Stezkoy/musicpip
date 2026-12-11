package com.musicpip.app.data

import android.graphics.Bitmap
import android.media.session.MediaSession

data class NotificationSnapshot(
    val packageName: String,
    val id: Int,
    val postTime: Long,
    val token: MediaSession.Token?,
    val title: String?,
    val text: String?,
    val subText: String?,
    val largeIcon: Bitmap?,
    val actions: List<NotificationActionInfo>,
    val progress: Int?,
    val progressMax: Int?,
    val progressIndeterminate: Boolean,
    val isPlayingGuess: Boolean?
)
