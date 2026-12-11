package com.musicpip.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.musicpip.app.data.MediaRepository
import com.musicpip.app.data.PlayerOptionData
import kotlinx.coroutines.flow.StateFlow

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MediaRepository.get(application)

    val state: StateFlow<com.musicpip.app.data.PlayerUiState> = repository.state

    fun start() = repository.start()

    fun stop() = repository.stop()

    fun refreshAccess() = repository.refreshAccess()

    fun setMode(modeId: String) = repository.setMode(modeId)

    fun openSelectedPlayer(): Boolean = repository.openSelectedPlayer()

    fun playPause() = repository.playPause()

    fun next() = repository.next()

    fun previous() = repository.previous()

    fun toggleLike() = repository.toggleLike()

    fun playerOptions(): List<PlayerOptionData> = repository.playerOptions()
}
