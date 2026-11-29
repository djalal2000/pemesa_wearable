package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

internal fun collectionAccent(state: CollectionDisplayState?): Int = when (state) {
    CollectionDisplayState.RUNNING -> Color.rgb(94, 217, 188)
    CollectionDisplayState.PAUSED, CollectionDisplayState.STARTING -> Color.rgb(255, 209, 138)
    CollectionDisplayState.STOPPED -> Color.rgb(255, 159, 166)
    else -> Color.rgb(162, 191, 203)
}

/** Full-screen border, with no independent timer or animation. */
class CollectionClockView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bounds = RectF()
    private val track = Color.rgb(39, 65, 77)
    private var snapshot: CollectionClockSnapshot? = null

    internal fun render(next: CollectionClockSnapshot?) {
        if (snapshot == next) return
        snapshot = next
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val diameter = min(width, height).toFloat()
        if (diameter <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        ring.strokeWidth = diameter * 0.016f
        val radius = diameter / 2f - ring.strokeWidth / 2f - diameter * 0.012f
        if (radius <= 0f) return
        bounds.set(cx - radius, cy - radius, cx + radius, cy + radius)
        ring.color = track
        canvas.drawOval(bounds, ring)
        val state = snapshot?.state
        if (state == CollectionDisplayState.RUNNING || state == CollectionDisplayState.PAUSED || state == CollectionDisplayState.STOPPED) {
            ring.color = collectionAccent(state)
            val sweep = hourlyClockSweep(snapshot?.seconds ?: 0L)
            if (sweep >= 360f) canvas.drawOval(bounds, ring)
            else if (sweep > 0f) canvas.drawArc(bounds, -90f, sweep, false, ring)
        }
    }
}
