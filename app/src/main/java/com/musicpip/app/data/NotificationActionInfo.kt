package com.musicpip.app.data

import android.app.PendingIntent

data class NotificationActionInfo(
    val title: String,
    val pendingIntent: PendingIntent?,
    val semanticAction: Int
)
