package com.musicpip.app.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.musicpip.app.data.MediaRepository

class MediaNotificationListener : NotificationListenerService() {

    private val repository: MediaRepository
        get() = MediaRepository.get(applicationContext)

    override fun onListenerConnected() {
        super.onListenerConnected()
        val active = try {
            activeNotifications?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        repository.onListenerConnected(active)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) {
            repository.onNotificationPosted(sbn)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null) {
            repository.onNotificationRemoved(sbn)
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        repository.onListenerDisconnected()
    }
}
