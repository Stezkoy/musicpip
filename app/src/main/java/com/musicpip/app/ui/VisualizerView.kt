package com.musicpip.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import com.musicpip.app.data.VisualizerStyle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

class VisualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        const val BAR_COUNT = 44
        private const val CAP_HEIGHT_DP = 2f
        private const val CAP_GAP_DP = 4f
        private const val BAR_GAP_DP = 2f
        private const val ATTACK = 0.35f
        private const val DECAY = 0.12f
        private const val PEAK_DECAY = 0.008f
        private const val SEGMENT_COUNT = 12
        private const val DOT_COUNT = 10
        private const val LINE_STROKE_DP = 2.2f
    }

    private val density = resources.displayMetrics.density
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePath = Path()
    private val levels = FloatArray(BAR_COUNT)
    private val targets = FloatArray(BAR_COUNT)
    private val peaks = FloatArray(BAR_COUNT)
    private val capHeight = CAP_HEIGHT_DP * density
    private val capGap = CAP_GAP_DP * density
    private val barGap = BAR_GAP_DP * density
    private var barWidth = 0f
    private var colors = intArrayOf(
        0xFFFF3B30.toInt(),
        0xFFFFD60A.toInt(),
        0xFF34C759.toInt()
    )
    private var style = VisualizerStyle.SOLID
    private var playing = false
    private var simulated = true
    private var lastFrameNanos = 0L
    private var animationRunning = false
    private val choreographer = Choreographer.getInstance()
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!animationRunning) return
            update(frameTimeNanos)
            invalidate()
            if (shouldAnimate()) {
                choreographer.postFrameCallback(this)
            } else {
                animationRunning = false
            }
        }
    }

    init {
        barPaint.style = Paint.Style.FILL
        capPaint.style = Paint.Style.FILL
        linePaint.style = Paint.Style.STROKE
        linePaint.strokeCap = Paint.Cap.ROUND
        linePaint.strokeJoin = Paint.Join.ROUND
        linePaint.strokeWidth = LINE_STROKE_DP * density
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setPlaying(value: Boolean) {
        if (playing == value) return
        playing = value
        if (value || hasLevels() || hasPeaks()) {
            startAnimation()
        } else {
            stopAnimation()
        }
        invalidate()
    }

    fun setSimulated(value: Boolean) {
        if (simulated == value) return
        simulated = value
        if (value) {
            startAnimation()
        }
    }

    fun setRealLevels(data: FloatArray) {
        if (simulated) simulated = false
        val count = minOf(data.size, BAR_COUNT)
        for (i in 0 until count) {
            targets[i] = data[i].coerceIn(0f, 1f)
        }
        for (i in count until BAR_COUNT) {
            targets[i] = 0f
        }
        startAnimation()
    }

    fun setStyle(value: VisualizerStyle) {
        if (style == value) return
        style = value
        invalidate()
    }

    fun setColors(value: IntArray) {
        if (value.size < 2) return
        if (colors.contentEquals(value)) return
        colors = value.copyOf()
        rebuildShader()
        invalidate()
    }

    private fun startAnimation() {
        if (animationRunning || !isShown) return
        animationRunning = true
        lastFrameNanos = 0L
        choreographer.postFrameCallback(frameCallback)
    }

    private fun stopAnimation() {
        animationRunning = false
        choreographer.removeFrameCallback(frameCallback)
    }

    private fun hasLevels(): Boolean {
        for (level in levels) {
            if (level > 0.01f) return true
        }
        return false
    }

    private fun hasPeaks(): Boolean {
        for (peak in peaks) {
            if (peak > 0.01f) return true
        }
        return false
    }

    private fun shouldAnimate(): Boolean =
        (simulated && playing) || hasLevels() || hasPeaks()

    private fun update(frameTimeNanos: Long) {
        if (simulated) {
            val t = frameTimeNanos / 1_000_000_000f
            for (i in 0 until BAR_COUNT) {
                val phase = i * 0.73f
                val wave = abs(sin(t * (1.2f + i * 0.035f) + phase))
                val burst = abs(sin(t * 0.55f + phase * 0.7f)).pow(10)
                targets[i] = if (playing) {
                    (0.18f + wave * 0.55f + burst * 0.35f).coerceIn(0f, 1f)
                } else {
                    0f
                }
            }
        } else if (!playing) {
            // Реальный FFT больше не приходит на паузе — отпускаем столбики к нулю,
            // как в имитации, иначе они застывают на последнем кадре.
            for (i in 0 until BAR_COUNT) {
                targets[i] = 0f
            }
        }
        val dt = if (lastFrameNanos == 0L) {
            1f / 60f
        } else {
            ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
        }
        lastFrameNanos = frameTimeNanos
        val frames = (dt * 60f).coerceIn(0.5f, 2f)
        for (i in 0 until BAR_COUNT) {
            val target = targets[i]
            val current = levels[i]
            val rate = if (target > current) ATTACK else DECAY
            levels[i] = current + (target - current) * (rate * frames).coerceIn(0f, 1f)
            peaks[i] = max(levels[i], peaks[i] - PEAK_DECAY * frames)
        }
    }

    private fun rebuildShader() {
        val left = paddingLeft.toFloat()
        val right = (width - paddingRight).toFloat()
        if (right <= left) return
        val positions = FloatArray(colors.size) { index ->
            if (colors.size == 1) 0f else index / (colors.size - 1).toFloat()
        }
        val shader = LinearGradient(
            left,
            0f,
            right,
            0f,
            colors,
            positions,
            Shader.TileMode.CLAMP
        )
        barPaint.shader = shader
        capPaint.shader = shader
        linePaint.shader = shader
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val usable = (w - paddingLeft - paddingRight).toFloat().coerceAtLeast(1f)
        barWidth = ((usable - barGap * (BAR_COUNT - 1)) / BAR_COUNT).coerceAtLeast(1f)
        rebuildShader()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (barWidth <= 0f) return
        val left = paddingLeft.toFloat()
        val bottom = (height - paddingBottom).toFloat()
        val top = paddingTop.toFloat()
        val usable = (bottom - top - capGap - capHeight).coerceAtLeast(1f)
        if (style == VisualizerStyle.LINE) {
            drawLineStyle(canvas, left, bottom, usable)
            return
        }
        val step = barWidth + barGap
        for (i in 0 until BAR_COUNT) {
            val x = left + i * step
            val level = levels[i].coerceIn(0f, 1f)
            when (style) {
                VisualizerStyle.SOLID -> {
                    val h = level * usable
                    if (h > 0f) {
                        canvas.drawRect(x, bottom - h, x + barWidth, bottom, barPaint)
                    }
                }
                VisualizerStyle.LINES -> {
                    val lineWidth = (barWidth * 0.3f).coerceAtLeast(1.5f * density)
                    val center = x + barWidth / 2f
                    val h = level * usable
                    if (h > 0f) {
                        canvas.drawRect(
                            center - lineWidth / 2f,
                            bottom - h,
                            center + lineWidth / 2f,
                            bottom,
                            barPaint
                        )
                    }
                }
                VisualizerStyle.SEGMENTS -> {
                    val slot = usable / SEGMENT_COUNT
                    val segmentHeight = (slot * 0.68f).coerceAtLeast(1f)
                    for (segment in 0 until SEGMENT_COUNT) {
                        if (level * SEGMENT_COUNT <= segment + 0.35f) break
                        val segmentBottom = bottom - segment * slot
                        canvas.drawRect(
                            x,
                            segmentBottom - segmentHeight,
                            x + barWidth,
                            segmentBottom,
                            barPaint
                        )
                    }
                }
                VisualizerStyle.DOTS -> {
                    val slot = usable / DOT_COUNT
                    val radius = minOf(barWidth * 0.25f, slot * 0.32f)
                        .coerceAtLeast(1.2f * density)
                    val centerX = x + barWidth / 2f
                    for (dot in 0 until DOT_COUNT) {
                        if (level * DOT_COUNT <= dot + 0.35f) break
                        val centerY = bottom - slot * (dot + 0.5f)
                        canvas.drawCircle(centerX, centerY, radius, barPaint)
                    }
                }
                VisualizerStyle.LINE -> Unit
            }
            if (style != VisualizerStyle.DOTS) {
                val peak = peaks[i].coerceIn(0f, 1f)
                if (peak > 0.02f) {
                    val capY = (bottom - peak * usable - capGap - capHeight)
                        .coerceAtLeast(top)
                    val capLeft = if (style == VisualizerStyle.LINES) {
                        x + barWidth * 0.2f
                    } else {
                        x
                    }
                    val capRight = if (style == VisualizerStyle.LINES) {
                        x + barWidth * 0.8f
                    } else {
                        x + barWidth
                    }
                    canvas.drawRect(capLeft, capY, capRight, capY + capHeight, capPaint)
                }
            }
        }
    }

    private fun drawLineStyle(canvas: Canvas, left: Float, bottom: Float, usable: Float) {
        var maxLevel = 0f
        for (i in 0 until BAR_COUNT) {
            if (levels[i] > maxLevel) maxLevel = levels[i]
        }
        if (maxLevel <= 0.01f) return
        val right = (width - paddingRight).toFloat()
        val span = (right - left).coerceAtLeast(1f)
        val strokeHalf = linePaint.strokeWidth / 2f
        val baseline = bottom - strokeHalf
        val height = (usable - strokeHalf).coerceAtLeast(1f)
        linePath.reset()
        for (i in 0 until BAR_COUNT) {
            val x = left + span * i / (BAR_COUNT - 1)
            val y = baseline - levels[i].coerceIn(0f, 1f) * height
            if (i == 0) {
                linePath.moveTo(x, y)
            } else {
                linePath.lineTo(x, y)
            }
        }
        canvas.drawPath(linePath, linePaint)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isShown) startAnimation()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) {
            startAnimation()
        } else {
            stopAnimation()
        }
    }
}
