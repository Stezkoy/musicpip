package com.musicpip.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.musicpip.app.BuildConfig
import com.musicpip.app.R
import com.musicpip.app.data.AppSettings
import com.musicpip.app.data.ControlStyle
import com.musicpip.app.data.SettingsStore
import com.musicpip.app.data.VisualizerColorMode
import com.musicpip.app.data.VisualizerStyle
import com.musicpip.app.data.UpdateCheckResult
import com.musicpip.app.data.UpdateChecker
import com.musicpip.app.databinding.ActivitySettingsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private var bindingValues = false
    private var updateCheckRunning = false
    private var monoColor = 0
    private val monoColorOptions = intArrayOf(
        0,
        0xFFFF3B30.toInt(),
        0xFFFF9500.toInt(),
        0xFFFFD60A.toInt(),
        0xFF34C759.toInt(),
        0xFF32ADE6.toInt(),
        0xFF007AFF.toInt(),
        0xFFAF52DE.toInt(),
        0xFFFFFFFF.toInt()
    )
    private val recordAudioPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            binding.realSpectrumSwitch.isChecked = true
            save()
        } else {
            bindingValues = true
            binding.realSpectrumSwitch.isChecked = false
            bindingValues = false
            save()
            Toast.makeText(
                this,
                R.string.settings_visualizer_permission_denied,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupSystemBars()

        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets()
        applyThemeSections()
        setupSliders()
        setupMonoColorRow()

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

    private fun applyThemeSections() {
        val night = isNightTheme()
        binding.dimGroup.isVisible = night
        binding.lightenGroup.isVisible = !night
    }

    private fun setupSliders() {
        binding.blurSlider.apply {
            valueFrom = AppSettings.BLUR_MIN.toFloat()
            valueTo = AppSettings.BLUR_MAX.toFloat()
            stepSize = 1f
        }
        binding.crossfadeSlider.apply {
            valueFrom = AppSettings.CROSSFADE_MIN.toFloat()
            valueTo = AppSettings.CROSSFADE_MAX.toFloat()
            stepSize = 1f
        }
        binding.dimSlider.apply {
            valueFrom = AppSettings.DIM_MIN.toFloat()
            valueTo = AppSettings.DIM_MAX.toFloat()
            stepSize = 1f
        }
        binding.lightenSlider.apply {
            valueFrom = AppSettings.LIGHTEN_MIN.toFloat()
            valueTo = AppSettings.LIGHTEN_MAX.toFloat()
            stepSize = 1f
        }
        binding.pillSizeSlider.apply {
            valueFrom = AppSettings.PILL_MIN.toFloat()
            valueTo = AppSettings.PILL_MAX.toFloat()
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
        binding.crossfadeSlider.addOnChangeListener { _, _, _ -> save() }
        binding.dimSlider.addOnChangeListener { _, _, _ -> save() }
        binding.lightenSlider.addOnChangeListener { _, _, _ -> save() }
        binding.pillSizeSlider.addOnChangeListener { _, _, _ -> save() }
        binding.likeSizeSlider.addOnChangeListener { _, _, _ -> save() }
        binding.titleSizeSlider.addOnChangeListener { _, _, _ -> save() }
        binding.artistSizeSlider.addOnChangeListener { _, _, _ -> save() }

        binding.autoUpdateSwitch.setOnCheckedChangeListener { _, _ -> save() }
        binding.checkUpdatesButton.setOnClickListener { checkForUpdates() }
        binding.controlStyleGroup.setOnCheckedStateChangeListener { _, _ ->
            if (!bindingValues) save()
        }
        binding.visualizerSwitch.setOnCheckedChangeListener { _, checked ->
            if (!bindingValues) {
                binding.realSpectrumSwitch.isVisible = checked
                updateMonoRowVisibility()
                save()
            }
        }
        binding.realSpectrumSwitch.setOnCheckedChangeListener { _, checked ->
            if (bindingValues) return@setOnCheckedChangeListener
            if (!checked) {
                save()
                return@setOnCheckedChangeListener
            }
            if (hasRecordAudioPermission()) {
                save()
            } else {
                recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        binding.visualizerStyleGroup.setOnCheckedStateChangeListener { _, _ ->
            if (!bindingValues) save()
        }
        binding.visualizerColorGroup.setOnCheckedStateChangeListener { _, _ ->
            if (!bindingValues) {
                updateMonoRowVisibility()
                save()
            }
        }
    }

    private fun setupMonoColorRow() {
        if (binding.monoColorRow.childCount > 0) return
        for (color in monoColorOptions) {
            val swatch = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply {
                    marginEnd = dp(8)
                }
                isClickable = true
                isFocusable = true
                contentDescription = if (color == 0) {
                    getString(R.string.visualizer_color_accent)
                } else {
                    String.format("#%06X", color and 0xFFFFFF)
                }
                setOnClickListener {
                    monoColor = color
                    renderMonoSwatches()
                    save()
                }
            }
            binding.monoColorRow.addView(swatch)
        }
        renderMonoSwatches()
    }

    private fun renderMonoSwatches() {
        if (binding.monoColorRow.childCount == 0) return
        val accent = ContextCompat.getColor(this, R.color.accent_primary)
        val idleStroke = ContextCompat.getColor(this, R.color.text_tertiary)
        for (index in 0 until binding.monoColorRow.childCount) {
            val option = monoColorOptions.getOrNull(index) ?: continue
            val selected = monoColor == option
            val fill = if (option == 0) accent else option
            val brightness = (
                Color.red(fill) * 299 +
                    Color.green(fill) * 587 +
                    Color.blue(fill) * 114
                ) / 1000
            val selectedStroke = if (brightness > 160) Color.BLACK else Color.WHITE
            val drawable = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fill)
                setStroke(
                    if (selected) dp(3) else dp(1),
                    if (selected) selectedStroke else idleStroke
                )
            }
            binding.monoColorRow.getChildAt(index).background = drawable
        }
        updateMonoRowVisibility()
    }

    private fun updateMonoRowVisibility() {
        binding.monoColorRow.isVisible =
            binding.visualizerSwitch.isChecked &&
                checkedVisualizerColorMode() == VisualizerColorMode.MONO
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun bind(settings: AppSettings) {
        bindingValues = true
        binding.hideArtworkSwitch.isChecked = settings.hideArtwork
        binding.blurSlider.value = settings.blurStrength.toFloat()
        binding.crossfadeSlider.value = settings.crossfadeMs.toFloat()
        binding.dimSlider.value = settings.backgroundDim.toFloat()
        binding.lightenSlider.value = settings.backgroundLighten.toFloat()
        binding.pillSizeSlider.value = settings.pillSizeDp.toFloat()
        binding.likeSizeSlider.value = settings.likeSizeDp.toFloat()
        binding.titleSizeSlider.value = settings.titleTextSizeSp.toFloat()
        binding.artistSizeSlider.value = settings.artistTextSizeSp.toFloat()
        binding.autoUpdateSwitch.isChecked = settings.autoCheckUpdates
        binding.controlStyleGroup.check(styleChipId(settings.controlStyle))
        binding.visualizerSwitch.isChecked = settings.visualizerEnabled
        binding.realSpectrumSwitch.isVisible = settings.visualizerEnabled
        binding.realSpectrumSwitch.isChecked =
            settings.visualizerRealSpectrum && hasRecordAudioPermission()
        binding.visualizerStyleGroup.check(visualizerStyleChipId(settings.visualizerStyle))
        binding.visualizerColorGroup.check(visualizerColorChipId(settings.visualizerColorMode))
        monoColor = settings.visualizerMonoColor
        renderMonoSwatches()
        binding.updateStatus.text = getString(
            R.string.settings_current_version,
            BuildConfig.VERSION_NAME
        )
        updateLabels()
        bindingValues = false
    }

    private fun save() {
        if (bindingValues) return
        val settings = AppSettings(
            hideArtwork = binding.hideArtworkSwitch.isChecked,
            blurStrength = binding.blurSlider.value.roundToInt()
                .coerceIn(AppSettings.BLUR_MIN, AppSettings.BLUR_MAX),
            crossfadeMs = binding.crossfadeSlider.value.roundToInt()
                .coerceIn(AppSettings.CROSSFADE_MIN, AppSettings.CROSSFADE_MAX),
            backgroundDim = binding.dimSlider.value.roundToInt()
                .coerceIn(AppSettings.DIM_MIN, AppSettings.DIM_MAX),
            backgroundLighten = binding.lightenSlider.value.roundToInt()
                .coerceIn(AppSettings.LIGHTEN_MIN, AppSettings.LIGHTEN_MAX),
            pillSizeDp = binding.pillSizeSlider.value.roundToInt()
                .coerceIn(AppSettings.PILL_MIN, AppSettings.PILL_MAX),
            likeSizeDp = binding.likeSizeSlider.value.roundToInt()
                .coerceIn(AppSettings.LIKE_MIN, AppSettings.LIKE_MAX),
            controlStyle = checkedControlStyle(),
            titleTextSizeSp = binding.titleSizeSlider.value.roundToInt()
                .coerceIn(AppSettings.TITLE_MIN, AppSettings.TITLE_MAX),
            artistTextSizeSp = binding.artistSizeSlider.value.roundToInt()
                .coerceIn(AppSettings.ARTIST_MIN, AppSettings.ARTIST_MAX),
            visualizerEnabled = binding.visualizerSwitch.isChecked,
            visualizerRealSpectrum = binding.realSpectrumSwitch.isChecked,
            visualizerStyle = checkedVisualizerStyle(),
            visualizerColorMode = checkedVisualizerColorMode(),
            visualizerMonoColor = monoColor,
            autoCheckUpdates = binding.autoUpdateSwitch.isChecked
        )
        SettingsStore.write(this, settings)
        updateLabels()
    }

    private fun styleChipId(style: ControlStyle): Int = when (style) {
        ControlStyle.SOLID -> R.id.styleSolidChip
        ControlStyle.TONAL -> R.id.styleTonalChip
        ControlStyle.PILL -> R.id.stylePillChip
        ControlStyle.FLAT -> R.id.styleFlatChip
        ControlStyle.SQUIRCLE -> R.id.styleSquircleChip
    }

    private fun checkedControlStyle(): ControlStyle = when (binding.controlStyleGroup.checkedChipId) {
        R.id.styleTonalChip -> ControlStyle.TONAL
        R.id.stylePillChip -> ControlStyle.PILL
        R.id.styleFlatChip -> ControlStyle.FLAT
        R.id.styleSquircleChip -> ControlStyle.SQUIRCLE
        else -> ControlStyle.SOLID
    }

    private fun visualizerStyleChipId(style: VisualizerStyle): Int = when (style) {
        VisualizerStyle.SOLID -> R.id.visualizerSolidChip
        VisualizerStyle.LINES -> R.id.visualizerLinesChip
        VisualizerStyle.SEGMENTS -> R.id.visualizerSegmentsChip
        VisualizerStyle.DOTS -> R.id.visualizerDotsChip
    }

    private fun checkedVisualizerStyle(): VisualizerStyle =
        when (binding.visualizerStyleGroup.checkedChipId) {
            R.id.visualizerLinesChip -> VisualizerStyle.LINES
            R.id.visualizerSegmentsChip -> VisualizerStyle.SEGMENTS
            R.id.visualizerDotsChip -> VisualizerStyle.DOTS
            else -> VisualizerStyle.SOLID
        }

    private fun visualizerColorChipId(mode: VisualizerColorMode): Int = when (mode) {
        VisualizerColorMode.COVER -> R.id.visualizerCoverChip
        VisualizerColorMode.SPECTRUM -> R.id.visualizerSpectrumChip
        VisualizerColorMode.ACCENT -> R.id.visualizerAccentChip
        VisualizerColorMode.MONO -> R.id.visualizerMonoChip
    }

    private fun checkedVisualizerColorMode(): VisualizerColorMode =
        when (binding.visualizerColorGroup.checkedChipId) {
            R.id.visualizerSpectrumChip -> VisualizerColorMode.SPECTRUM
            R.id.visualizerAccentChip -> VisualizerColorMode.ACCENT
            R.id.visualizerMonoChip -> VisualizerColorMode.MONO
            else -> VisualizerColorMode.COVER
        }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    private fun checkForUpdates() {
        if (updateCheckRunning) return
        updateCheckRunning = true
        binding.checkUpdatesButton.isEnabled = false
        binding.updateStatus.text = getString(R.string.update_checking)
        SettingsStore.markUpdateChecked(this)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { UpdateChecker.check() }
            updateCheckRunning = false
            if (isFinishing || isDestroyed) return@launch
            binding.checkUpdatesButton.isEnabled = true
            when (result) {
                is UpdateCheckResult.Available -> {
                    binding.updateStatus.text = getString(
                        R.string.update_status_available,
                        result.info.versionName
                    )
                    showUpdateDialog(result.info)
                }
                UpdateCheckResult.UpToDate -> {
                    binding.updateStatus.text = getString(R.string.update_up_to_date)
                    Toast.makeText(
                        this@SettingsActivity,
                        R.string.update_up_to_date,
                        Toast.LENGTH_SHORT
                    ).show()
                }
                UpdateCheckResult.NoReleases -> {
                    binding.updateStatus.text = getString(R.string.update_no_releases)
                    Toast.makeText(
                        this@SettingsActivity,
                        R.string.update_no_releases,
                        Toast.LENGTH_SHORT
                    ).show()
                }
                is UpdateCheckResult.Failure -> {
                    binding.updateStatus.text = if (BuildConfig.DEBUG) {
                        "${getString(R.string.update_status_failed)}: ${result.message}"
                    } else {
                        getString(R.string.update_status_failed)
                    }
                    Toast.makeText(
                        this@SettingsActivity,
                        R.string.update_check_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun updateLabels() {
        binding.blurValue.text = getString(
            R.string.settings_value_percent,
            binding.blurSlider.value.roundToInt()
        )
        binding.crossfadeValue.text = getString(
            R.string.settings_value_ms,
            binding.crossfadeSlider.value.roundToInt()
        )
        binding.dimValue.text = getString(
            R.string.settings_value_percent,
            binding.dimSlider.value.roundToInt()
        )
        binding.lightenValue.text = getString(
            R.string.settings_value_percent,
            binding.lightenSlider.value.roundToInt()
        )
        binding.pillSizeValue.text = getString(
            R.string.settings_value_dp,
            binding.pillSizeSlider.value.roundToInt()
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
