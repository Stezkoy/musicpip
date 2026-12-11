package com.musicpip.app.data

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import com.musicpip.app.util.ActionMatcher
import com.musicpip.app.util.BitmapUtils

object NotificationParser {

    fun parse(context: Context, sbn: StatusBarNotification): NotificationSnapshot? {
        val notification = sbn.notification ?: return null
        val extras = notification.extras ?: return null
        val token = readMediaSessionToken(extras)
        val isTransport = notification.category == Notification.CATEGORY_TRANSPORT
        if (token == null && !isTransport) return null

        val actions = notification.actions?.map { action ->
            NotificationActionInfo(
                title = action.title?.toString()?.trim().orEmpty(),
                pendingIntent = action.actionIntent,
                semanticAction = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    action.semanticAction
                } else {
                    0
                }
            )
        }.orEmpty()

        val hasPause = actions.any { ActionMatcher.isPause(it.title) }
        val hasPlay = actions.any { ActionMatcher.isPlay(it.title) }
        val playingGuess = when {
            hasPause && !hasPlay -> true
            hasPlay && !hasPause -> false
            else -> null
        }

        val progress = if (extras.containsKey(Notification.EXTRA_PROGRESS)) {
            extras.getInt(Notification.EXTRA_PROGRESS, -1).takeIf { it >= 0 }
        } else {
            null
        }
        val progressMax = if (extras.containsKey(Notification.EXTRA_PROGRESS_MAX)) {
            extras.getInt(Notification.EXTRA_PROGRESS_MAX, -1).takeIf { it > 0 }
        } else {
            null
        }

        return NotificationSnapshot(
            packageName = sbn.packageName,
            id = sbn.id,
            postTime = sbn.postTime,
            token = token,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)
                ?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            text = extras.getCharSequence(Notification.EXTRA_TEXT)
                ?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
                ?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            largeIcon = readLargeIcon(context, extras),
            actions = actions,
            progress = progress,
            progressMax = progressMax,
            progressIndeterminate = extras.getBoolean(
                Notification.EXTRA_PROGRESS_INDETERMINATE,
                false
            ),
            isPlayingGuess = playingGuess
        )
    }

    private fun readMediaSessionToken(extras: Bundle): MediaSession.Token? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        } else {
            @Suppress("DEPRECATION")
            (extras.getParcelable(Notification.EXTRA_MEDIA_SESSION) as? MediaSession.Token)
        }
    }

    private fun readLargeIcon(context: Context, extras: Bundle): Bitmap? {
        val keys = listOf(
            Notification.EXTRA_LARGE_ICON_BIG,
            Notification.EXTRA_LARGE_ICON
        )
        for (key in keys) {
            when (val value = extras.get(key)) {
                is Bitmap -> return value
                is Icon -> {
                    val drawable = try {
                        value.loadDrawable(context)
                    } catch (_: Exception) {
                        null
                    }
                    if (drawable != null) {
                        return BitmapUtils.drawableToBitmap(drawable)
                    }
                }
            }
        }
        return null
    }
}
