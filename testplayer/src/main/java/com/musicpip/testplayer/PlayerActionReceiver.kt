package com.musicpip.testplayer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class PlayerActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        TestPlayerController.init(context)
        when (action) {
            TestPlayerController.ACTION_PLAY_PAUSE -> TestPlayerController.playPause()
            TestPlayerController.ACTION_PREVIOUS -> TestPlayerController.previous()
            TestPlayerController.ACTION_NEXT -> TestPlayerController.next()
            TestPlayerController.ACTION_LIKE -> TestPlayerController.toggleLike()
        }
    }
}
