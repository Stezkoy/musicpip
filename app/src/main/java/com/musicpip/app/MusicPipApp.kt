package com.musicpip.app

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.musicpip.app.data.MediaRepository

class MusicPipApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        MediaRepository.get(this)
    }
}
