package com.musicpip.app.data

import android.graphics.drawable.Drawable

data class PlayerOptionData(
    val id: String,
    val title: String,
    val subtitle: String?,
    val icon: Drawable?,
    val monochromeIcon: Boolean,
    val selected: Boolean,
    val enabled: Boolean
)
