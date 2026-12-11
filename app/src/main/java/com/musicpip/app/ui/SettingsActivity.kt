package com.musicpip.app.ui

import android.graphics.Color
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import com.musicpip.app.BuildConfig
import com.musicpip.app.R
import com.musicpip.app.data.AppSettings
import com.musicpip.app.data.SettingsStore
import com.musicpip.app.databinding.ActivitySettingsBinding
import android.content.Intent
import kotlin.math.roundToInt

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var bindingValues = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets()
        setupSliders()

        binding.backButton.setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        binding.resetButton.setOnClickListener {
            SettingsStore.reset(this)
            bind(SettingsStore.read(this))
        }
        binding.diagnosticsButton.isVisible = BuildConfig.DEBUG
        binding.diagnosticsButton.setOnClickListener {
            startActivity(Intent(this, DiagnosticsActivity::class.java))
        }

        bind(SettingsStore.read(this))
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsRoot) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            binding.settingsContent.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.settingsRoot)
    }

    private fun setupSliders() {
        binding.blurSlider.apply {
            valueFrom = AppSettings.BLUR_MIN.toFloat()
            valueTo = AppSettings.BLUR_MAX.toFloat()
            stepSize = 1f
        }
        binding.dimSlider.apply {
            valueFrom = AppSettings.DIM_MIN.toFloat()
            valueTo = AppSettings.DIM_MAX.toFloat()
            stepSize = 1f
        }
        binding.playSizeSlider.apply {
            valueFrom = AppSettings.PLAY_MIN.toFloat()
            valueTo = AppSettings.PLAY_MAX.toFloat()
            stepSize = 1f
        }
        binding.skipSizeSlider.apply {
            valueFrom = AppSettings.SKIP_MIN.toFloat()
            valueTo = AppSettings.SKIP_MAX.toFloat()
            stepSize = 1f
        }
        binding.likeSizeSlider.apply {
            valueFrom = AppSettings.LIKE_MIN.toFloat()
            valueTo = AppSettings.LIKE_MAX.toFloat()
            stepSize = 1f
        }
        binding.titleSizeSlider.apply {
            valueFrom = AppSettings.TITLE_MIN.toFloat()
            valueTo = AppSettings.TITLE_MAX.toFloat()
            stepSize = 1f
        }
        binding.artistSizeSlider.apply {
            valueFrom = AppSettings.ARTIST_MIN.toFloat()
            valueTo = AppSettings.ARTIST_MAX.toFloat()
            stepSize = 1f
        }

        binding.hideArtworkSwitch.setOnCheckedChangeListener { _, _ -> save() }
        binding.blurSlider.addOnChangeListener { _, _, _ -> save() }
        binding.dimSlider.addOnChangeListener { _, _, _ -> save() }
        binding.playSizeSlider.addOnChangeListener { _, _, _ -> save() }
        binding.skipSizeSlider.addOnChangeListener { _, _, _ -> save() }
        binding.likeSizeSlider.addOnChangeListener { _, _, _ -> save() }
        binding.titleSizeSlider.addOnChangeListener { _, _, _ -> save() }
        binding.artistSizeSlider.addOnChangeListener { _, _, _ -> save() }
    }

    private fun bind(settings: AppSettings) {
        bindingValues = true
        binding.hideArtworkSwitch.isChecked = settings.hideArtwork
        binding.blurSlider.value = settings.blurStrength.toFloat()
        binding.dimSlider.value = settings.backgroundDim.toFloat()
        binding.playSizeSlider.value = settings.playPauseSizeDp.toFloat()
        binding.skipSizeSlider.value = settings.skipSizeDp.toFloat()
        binding.likeSizeSlider.value = settings.likeSizeDp.toFloat()
        binding.titleSizeSlider.value = settings.titleTextSizeSp.toFloat()
        binding.artistSizeSlider.value = settings.artistTextSizeSp.toFloat()
        updateLabels()
        bindingValues = false
    }

    private fun save() {
        if (bindingValues) return
        val settings = AppSettings(
            hideArtwork = binding.hideArtworkSwitch.isChecked,
            blurStrength = binding.blurSlider.value.roundToInt()
                .coerceIn(AppSettings.BLUR_MIN, AppSettings.BLUR_MAX),
            backgroundDim = binding.dimSlider.value.roundToInt()
                .coerceIn(AppSettings.DIM_MIN, AppSettings.DIM_MAX),
            playPauseSizeDp = binding.playSizeSlider.value.roundToInt()
                .coerceIn(AppSettings.PLAY_MIN, AppSettings.PLAY_MAX),
            skipSizeDp = binding.skipSizeSlider.value.roundToInt()
                .coerceIn(AppSettings.SKIP_MIN, AppSettings.SKIP_MAX),
            likeSizeDp = binding.likeSizeSlider.value.roundToInt()
                .coerceIn(AppSettings.LIKE_MIN, AppSettings.LIKE_MAX),
            titleTextSizeSp = binding.titleSizeSlider.value.roundToInt()
                .coerceIn(AppSettings.TITLE_MIN, AppSettings.TITLE_MAX),
            artistTextSizeSp = binding.artistSizeSlider.value.roundToInt()
                .coerceIn(AppSettings.ARTIST_MIN, AppSettings.ARTIST_MAX)
        )
        SettingsStore.write(this, settings)
        updateLabels()
    }

    private fun updateLabels() {
        binding.blurValue.text = getString(
            R.string.settings_value_percent,
            binding.blurSlider.value.roundToInt()
        )
        binding.dimValue.text = getString(
            R.string.settings_value_percent,
            binding.dimSlider.value.roundToInt()
        )
        binding.playSizeValue.text = getString(
            R.string.settings_value_dp,
            binding.playSizeSlider.value.roundToInt()
        )
        binding.skipSizeValue.text = getString(
            R.string.settings_value_dp,
            binding.skipSizeSlider.value.roundToInt()
        )
        binding.likeSizeValue.text = getString(
            R.string.settings_value_dp,
            binding.likeSizeSlider.value.roundToInt()
        )
        binding.titleSizeValue.text = getString(
            R.string.settings_value_sp,
            binding.titleSizeSlider.value.roundToInt()
        )
        binding.artistSizeValue.text = getString(
            R.string.settings_value_sp,
            binding.artistSizeSlider.value.roundToInt()
        )
    }
}
