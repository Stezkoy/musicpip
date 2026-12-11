package com.musicpip.app.data

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable

class AppInfoCache(context: Context) {

    private val packageManager: PackageManager = context.applicationContext.packageManager
    private val labelCache = HashMap<String, String>()
    private val iconCache = HashMap<String, Drawable?>()
    private val installedCache = HashMap<String, Boolean>()

    fun label(packageName: String): String {
        labelCache[packageName]?.let { return it }
        val label = try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
        labelCache[packageName] = label
        return label
    }

    fun icon(packageName: String): Drawable? {
        if (iconCache.containsKey(packageName)) {
            return iconCache[packageName]
        }
        val icon = try {
            packageManager.getApplicationIcon(packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        iconCache[packageName] = icon
        return icon
    }

    fun isInstalled(packageName: String): Boolean {
        installedCache[packageName]?.let { return it }
        val installed = try {
            packageManager.getApplicationInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        installedCache[packageName] = installed
        return installed
    }
}
