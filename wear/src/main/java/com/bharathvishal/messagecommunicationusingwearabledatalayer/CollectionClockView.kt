package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.min

/** Native drawing only when the displayed time or state changes. */
class CollectionClockView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bounds = RectF()
    private val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val digits = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private val track = Color.rgb(39, 65, 77)
    private val green = Color.rgb(94, 217, 188)
    private val amber = Color.rgb(255, 209, 138)
    private val red = Color.rgb(255, 159, 166)
    private val neutral = Color.rgb(162, 191, 203)
    private var state: CollectionDisplayState? = null
    private var seconds = 0L
    private var time = "00:00:00"
    private var label = context.getString(R.string.collection_unavailable)
    private var accent = neutral

    init { contentDescription = "$label, $time" }

    internal fun render(snapshot: CollectionClockSnapshot?) {
        val nextState = snapshot?.state
        val nextSeconds = snapshot?.seconds ?: 0L
        if (state == nextState && seconds == nextSeconds) return
        state = nextState
        seconds = nextSeconds
        label = context.getString(when (state) {
            CollectionDisplayState.READY -> R.string.collection_ready
            CollectionDisplayState.STARTING -> R.string.collection_starting
            CollectionDisplayState.RUNNING -> R.string.collection_running
            CollectionDisplayState.PAUSED -> R.string.collection_paused
            CollectionDisplayState.STOPPED -> R.string.collection_stopped
            null -> R.string.collection_unavailable
        })
        accent = when (state) {
            CollectionDisplayState.RUNNING -> green
            CollectionDisplayState.PAUSED, CollectionDisplayState.STARTING -> amber
            CollectionDisplayState.STOPPED -> red
            else -> neutral
        }
        time = String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
        contentDescription = "$label, $time"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val diameter = min(width, height).toFloat()
        if (diameter <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        ring.strokeWidth = diameter * 0.035f
        val radius = (diameter - ring.strokeWidth) / 2f - 2f
        if (radius <= 0f) return
        bounds.set(cx - radius, cy - radius, cx + radius, cy + radius)
        ring.color = track
        canvas.drawOval(bounds, ring)
        if (state == CollectionDisplayState.RUNNING || state == CollectionDisplayState.PAUSED || state == CollectionDisplayState.STOPPED) {
            ring.color = accent
            val sweep = (seconds % 60) * 6f
            if (sweep > 0f) canvas.drawArc(bounds, -90f, sweep, false, ring)
        }
        text.typeface = bold
        text.color = accent
        drawCentered(canvas, label.uppercase(Locale.getDefault()), cx, cy - diameter * 0.19f, diameter * 0.085f, diameter * 0.69f)
        text.typeface = digits
        text.color = Color.WHITE
        drawCentered(canvas, time, cx, cy + diameter * 0.035f, diameter * 0.20f, diameter * 0.82f)
    }

    private fun drawCentered(canvas: Canvas, value: String, x: Float, y: Float, size: Float, maxWidth: Float) {
        text.textSize = size
        val width = text.measureText(value)
        if (width > maxWidth) text.textSize = size * maxWidth / width
        val baseline = y - (text.ascent() + text.descent()) / 2f
        canvas.drawText(value, x, baseline, text)
    }
}
