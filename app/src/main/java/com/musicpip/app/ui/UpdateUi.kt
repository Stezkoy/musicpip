package com.musicpip.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.musicpip.app.BuildConfig
import com.musicpip.app.R
import com.musicpip.app.data.UpdateInfo

fun Context.showUpdateDialog(info: UpdateInfo) {
    val notes = info.notes.take(600).trim()
    val message = buildString {
        append(
            getString(
                R.string.update_available_message,
                info.versionName,
                BuildConfig.VERSION_NAME
            )
        )
        if (notes.isNotEmpty()) {
            append("\n\n")
            append(notes)
        }
    }

    val builder = MaterialAlertDialogBuilder(this)
        .setTitle(R.string.update_available_title)
        .setMessage(message)
        .setNegativeButton(R.string.update_later, null)

    val apkUrl = info.apkUrl
    if (apkUrl != null) {
        builder.setPositiveButton(R.string.update_download) { _, _ -> openUrl(apkUrl) }
        builder.setNeutralButton(R.string.update_open_github) { _, _ ->
            openUrl(info.releaseUrl)
        }
    } else {
        builder.setPositiveButton(R.string.update_open_github) { _, _ ->
            openUrl(info.releaseUrl)
        }
    }
    builder.show()
}

fun Context.openUrl(url: String) {
    if (url.isBlank()) return
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.update_url_error, Toast.LENGTH_LONG).show()
    } catch (_: Exception) {
        Toast.makeText(this, R.string.update_url_error, Toast.LENGTH_LONG).show()
    }
}
