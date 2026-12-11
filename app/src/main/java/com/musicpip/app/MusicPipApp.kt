package com.musicpip.app

import android.app.Application
import com.musicpip.app.data.MediaRepository

class MusicPipApp : Application() {
    override fun onCreate() {
        super.onCreate()
        MediaRepository.get(this)
    }
}
