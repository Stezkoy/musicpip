package com.musicpip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.musicpip.app.R
import com.musicpip.app.data.MediaRepository
import com.musicpip.app.databinding.ActivityDiagnosticsBinding

class DiagnosticsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDiagnosticsBinding
    private val repository by lazy { MediaRepository.get(application) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupSystemBars()

        binding = ActivityDiagnosticsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets()

        binding.diagnosticsText.typeface = Typeface.MONOSPACE
        binding.backButton.setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        binding.refreshButton.setOnClickListener { refresh() }
        binding.copyButton.setOnClickListener {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(
                ClipData.newPlainText("MusicPIP diagnostics", binding.diagnosticsText.text)
            )
            Toast.makeText(this, R.string.diagnostics_copied, Toast.LENGTH_SHORT).show()
        }
        refresh()
    }

    override fun onStart() {
        super.onStart()
        repository.start()
        refresh()
    }

    override fun onStop() {
        repository.stop()
        super.onStop()
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.diagnosticsRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            binding.diagnosticsContent.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.diagnosticsRoot)
    }

    private fun refresh() {
        binding.diagnosticsText.text = repository.diagnostics()
    }
}
