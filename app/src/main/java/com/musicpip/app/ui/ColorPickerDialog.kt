package com.musicpip.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import androidx.core.content.ContextCompat
import com.musicpip.app.R
import kotlin.math.roundToInt

class ColorPickerDialog(
    context: Context,
    private val initialColor: Int,
    private val onPicked: (Int) -> Unit
) : AppCompatDialog(context) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = context.resources.displayMetrics.density

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(20))
            setBackgroundResource(R.drawable.bg_default)
            layoutParams = ViewGroup.LayoutParams(dp(320), ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        root.addView(
            TextView(context).apply {
                text = context.getString(R.string.color_picker_title)
                textSize = 18f
                setTextColor(ContextCompat.getColor(context, R.color.screen_primary))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val preview = View(context).apply {
            background = roundedColor(initialColor, 8f * density)
        }
        root.addView(
            preview,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { topMargin = dp(12) }
        )

        val picker = ColorPickerView(context).apply {
            setColor(initialColor)
            onChanged = {
                preview.background = roundedColor(color, 8f * density)
            }
        }
        root.addView(
            picker,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(240)
            ).apply { topMargin = dp(12) }
        )

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.END
        }
        val cancel = Button(context).apply {
            text = context.getString(R.string.color_picker_cancel)
            setOnClickListener { dismiss() }
        }
        val ok = Button(context).apply {
            text = context.getString(R.string.color_picker_ok)
            setOnClickListener {
                onPicked(picker.color)
                dismiss()
            }
        }
        buttons.addView(
            cancel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
        )
        buttons.addView(
            ok,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            buttons,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        )

        setContentView(root)
    }

    private fun roundedColor(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(color)
        }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    private class ColorPickerView(context: Context) : View(context) {

        var hue = 0f
        var saturation = 0.9f
        var value = 0.9f
        var onChanged: (() -> Unit)? = null

        private val density = resources.displayMetrics.density
        private val boxRect = RectF()
        private val barRect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val markerFill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val markerDark = Paint(Paint.ANTI_ALIAS_FLAG)
        private val markerLight = Paint(Paint.ANTI_ALIAS_FLAG)

        val color: Int
            get() = Color.HSVToColor(floatArrayOf(hue, saturation, value))

        init {
            markerFill.style = Paint.Style.FILL
            markerDark.style = Paint.Style.STROKE
            markerDark.strokeWidth = 2f * density
            markerDark.color = 0x99000000.toInt()
            markerLight.style = Paint.Style.STROKE
            markerLight.strokeWidth = 1.5f * density
            markerLight.color = Color.WHITE
        }

        fun setColor(color: Int) {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            hue = hsv[0]
            saturation = hsv[1]
            value = hsv[2]
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val pad = 10f * density
            boxRect.set(pad, pad, w - pad, h * 0.72f)
            barRect.set(pad, h * 0.84f, w - pad, h * 0.94f)
        }

        override fun onDraw(canvas: Canvas) {
            val hueColor = Color.HSVToColor(floatArrayOf(hue, 1f, 1f))
            paint.shader = LinearGradient(
                boxRect.left,
                0f,
                boxRect.right,
                0f,
                intArrayOf(Color.WHITE, hueColor),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(boxRect, paint)
            paint.shader = LinearGradient(
                0f,
                boxRect.top,
                0f,
                boxRect.bottom,
                intArrayOf(0x00000000, 0xFF000000.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(boxRect, paint)

            paint.shader = LinearGradient(
                barRect.left,
                0f,
                barRect.right,
                0f,
                intArrayOf(
                    0xFFFF0000.toInt(),
                    0xFFFFFF00.toInt(),
                    0xFF00FF00.toInt(),
                    0xFF00FFFF.toInt(),
                    0xFF0000FF.toInt(),
                    0xFFFF00FF.toInt(),
                    0xFFFF0000.toInt()
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(
                barRect,
                6f * density,
                6f * density,
                paint
            )
            paint.shader = null

            val boxX = boxRect.left + saturation * boxRect.width()
            val boxY = boxRect.top + (1f - value) * boxRect.height()
            drawMarker(canvas, boxX, boxY)
            val barX = barRect.left + (hue / 360f) * barRect.width()
            drawMarker(canvas, barX, barRect.centerY())
        }

        private fun drawMarker(canvas: Canvas, x: Float, y: Float) {
            val radius = 7f * density
            markerFill.color = color
            canvas.drawCircle(x, y, radius, markerFill)
            canvas.drawCircle(x, y, radius, markerLight)
            canvas.drawCircle(x, y, radius + 1.2f * density, markerDark)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val x = event.x
                    val y = event.y
                    when {
                        boxRect.contains(x, y) -> {
                            saturation = ((x - boxRect.left) / boxRect.width())
                                .coerceIn(0f, 1f)
                            value = (1f - (y - boxRect.top) / boxRect.height())
                                .coerceIn(0f, 1f)
                            onChanged?.invoke()
                            invalidate()
                        }
                        barRect.contains(x, y) -> {
                            hue = ((x - barRect.left) / barRect.width() * 360f)
                                .coerceIn(0f, 360f)
                            onChanged?.invoke()
                            invalidate()
                        }
                    }
                }
            }
            return true
        }
    }
}
