package com.musicpip.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow

class AudioSpectrumSource(
    private val context: Context,
    private val barCount: Int,
    private val onLevels: (FloatArray) -> Unit,
    private val onUnavailable: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var visualizer: Visualizer? = null
    private var playing = false
    private var stopped = true
    private var failed = false
    private var hasSignal = false
    private var attempt = 0
    private var attemptStartedAt = 0L
    private val levels = FloatArray(barCount)

    private val checkRunnable = object : Runnable {
        override fun run() {
            if (stopped || failed || hasSignal || !playing) return
            if (System.currentTimeMillis() - attemptStartedAt >= STARTUP_TIMEOUT_MS) {
                handleAttemptFailure()
                return
            }
            mainHandler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    private val retryRunnable = Runnable {
        if (!stopped && !failed) openVisualizer()
    }

    fun start() {
        if (!stopped || failed || visualizer != null) return
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            fail()
            return
        }
        stopped = false
        attempt = 0
        openVisualizer()
    }

    private fun openVisualizer() {
        if (stopped || failed) return
        releaseVisualizer()
        hasSignal = false
        mainHandler.removeCallbacks(checkRunnable)
        try {
            val maxSize = try {
                Visualizer.getCaptureSizeRange().lastOrNull() ?: 1024
            } catch (_: Exception) {
                1024
            }
            val captureSize = 1024.coerceAtMost(maxSize)
            val instance = Visualizer(0)
            visualizer = instance
            instance.captureSize = captureSize
            instance.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        visualizer: Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int
                    ) {
                    }

                    override fun onFftDataCapture(
                        source: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int
                    ) {
                        if (stopped || failed || fft == null || source !== visualizer) return
                        val computed = computeLevels(fft)
                        var nonZero = false
                        for (value in computed) {
                            if (value > 0.01f) {
                                nonZero = true
                                break
                            }
                        }
                        if (nonZero && !hasSignal) {
                            hasSignal = true
                            mainHandler.removeCallbacks(checkRunnable)
                        }
                        if (!hasSignal) return
                        mainHandler.post {
                            if (!stopped && !failed && source === visualizer) {
                                onLevels(computed)
                            }
                        }
                    }
                },
                (Visualizer.getMaxCaptureRate() / 2).coerceAtLeast(1),
                false,
                true
            )
            instance.enabled = true
            attemptStartedAt = System.currentTimeMillis()
            if (playing) {
                mainHandler.postDelayed(checkRunnable, CHECK_INTERVAL_MS)
            }
        } catch (_: Exception) {
            releaseVisualizer()
            handleAttemptFailure()
        }
    }

    private fun handleAttemptFailure() {
        if (stopped || failed) return
        mainHandler.removeCallbacks(checkRunnable)
        releaseVisualizer()
        attempt++
        if (attempt >= MAX_ATTEMPTS) {
            fail()
            return
        }
        mainHandler.postDelayed(retryRunnable, RETRY_DELAY_MS)
    }

    fun setPlaying(value: Boolean) {
        if (playing == value) return
        playing = value
        mainHandler.removeCallbacks(checkRunnable)
        if (value && !stopped && !failed && visualizer != null && !hasSignal) {
            attemptStartedAt = System.currentTimeMillis()
            mainHandler.postDelayed(checkRunnable, CHECK_INTERVAL_MS)
        }
    }

    fun stop() {
        stopped = true
        mainHandler.removeCallbacks(checkRunnable)
        mainHandler.removeCallbacks(retryRunnable)
        releaseVisualizer()
    }

    private fun fail() {
        if (failed) return
        failed = true
        stopped = true
        mainHandler.removeCallbacks(checkRunnable)
        mainHandler.removeCallbacks(retryRunnable)
        releaseVisualizer()
        mainHandler.post(onUnavailable)
    }

    private fun releaseVisualizer() {
        val instance = visualizer ?: return
        visualizer = null
        try {
            instance.enabled = false
        } catch (_: Exception) {
        }
        try {
            instance.release()
        } catch (_: Exception) {
        }
    }

    private fun computeLevels(fft: ByteArray): FloatArray {
        val bins = fft.size / 2
        if (bins <= 2) return FloatArray(barCount)
        val minBin = 2
        val maxBin = minOf(bins - 1, 256)
        if (maxBin <= minBin) return FloatArray(barCount)
        val logMin = ln(minBin.toFloat())
        val logMax = ln(maxBin.toFloat())
        for (index in 0 until barCount) {
            val start = exp(logMin + (logMax - logMin) * index / barCount)
                .toInt()
                .coerceIn(minBin, maxBin)
            val end = exp(logMin + (logMax - logMin) * (index + 1) / barCount)
                .toInt()
                .coerceIn(start + 1, maxBin + 1)
            var sum = 0f
            var count = 0
            for (bin in start until end) {
                val real = fft[bin * 2].toInt()
                val imaginary = fft[bin * 2 + 1].toInt()
                sum += hypot(real.toFloat(), imaginary.toFloat())
                count++
            }
            val magnitude = if (count > 0) sum / count else 0f
            levels[index] = (magnitude / 128f).coerceIn(0f, 1f).pow(0.6f)
        }
        return levels.copyOf()
    }

    private companion object {
        private const val STARTUP_TIMEOUT_MS = 3_000L
        private const val CHECK_INTERVAL_MS = 500L
        private const val RETRY_DELAY_MS = 400L
        private const val MAX_ATTEMPTS = 3
    }
}
