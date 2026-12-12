package com.musicpip.testplayer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.musicpip.testplayer.databinding.ActivityTestPlayerBinding

class TestPlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTestPlayerBinding

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTestPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        TestPlayerController.init(this) { render() }
        binding.previous.setOnClickListener { TestPlayerController.previous() }
        binding.playPause.setOnClickListener { TestPlayerController.playPause() }
        binding.next.setOnClickListener { TestPlayerController.next() }
        binding.like.setOnClickListener { TestPlayerController.toggleLike() }
        binding.delayArt.isChecked = TestPlayerController.delayArtwork
        binding.delayArt.setOnCheckedChangeListener { _, checked ->
            TestPlayerController.delayArtwork = checked
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        TestPlayerController.setCallback { render() }
        render()
    }

    override fun onPause() {
        TestPlayerController.clearCallback()
        super.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            TestPlayerController.release()
        }
    }

    private fun render() {
        binding.status.text = if (TestPlayerController.isPlaying) "Playing" else "Paused"
        binding.trackTitle.text = TestPlayerController.currentTitle
        binding.trackArtist.text = TestPlayerController.currentArtist
        binding.artwork.setImageBitmap(TestPlayerController.currentArtwork)
        binding.progress.text = "%s / %s".format(
            formatTime(TestPlayerController.currentPositionMs),
            formatTime(TestPlayerController.currentDurationMs)
        )
        binding.playPause.text = if (TestPlayerController.isPlaying) "Pause" else "Play"
        binding.like.text = if (TestPlayerController.isLiked) "Unlike" else "Like"
    }

    private fun formatTime(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        val minutes = total / 60L
        val seconds = total % 60L
        return "%d:%02d".format(minutes, seconds)
    }
}
