package com.musicpip.app.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

object NotificationAccess {

    private const val ENABLED_LISTENERS = "enabled_notification_listeners"

    fun isGranted(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            ENABLED_LISTENERS
        ).orEmpty()
        val enabledPackages = flat.split(':')
            .mapNotNull { ComponentName.unflattenFromString(it)?.packageName }
            .toSet()
        return enabledPackages.contains(context.packageName)
    }

    fun settingsIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
}
