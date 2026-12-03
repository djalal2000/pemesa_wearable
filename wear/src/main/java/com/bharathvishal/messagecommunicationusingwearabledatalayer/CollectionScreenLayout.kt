package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.roundToInt

/** Places native controls inside the circular safe area, including on smaller watches. */
class CollectionScreenLayout @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {
    private data class Slot(val top: Float, val bottom: Float, val column: Int = 0, val width: Float = 1f)
    private val slots = mapOf(
        R.id.watchTitle to Slot(.075f, .145f),
        R.id.collectionState to Slot(.145f, .207f),
        R.id.collectionTime to Slot(.207f, .316f),
        R.id.deviceconnectionStatusTv to Slot(.316f, .39f),
        R.id.participantInfo to Slot(.40f, .475f),
        R.id.activityInfo to Slot(.475f, .558f),
        R.id.heartInfo to Slot(.565f, .655f, -1),
        R.id.stepsInfo to Slot(.565f, .655f, 1),
        R.id.lightInfo to Slot(.672f, .762f, -1),
        R.id.fatigueInfo to Slot(.672f, .762f, 1),
        R.id.quitStatus to Slot(.765f, .821f),
        R.id.quitPemesaButton to Slot(.822f, .94f, width = .9f)
    )
    private val childBounds = HashMap<Int, Rect>()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = View.MeasureSpec.getSize(widthMeasureSpec)
        val h = View.MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val d = min(w, h).toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val radius = d * .46f
        childBounds.clear()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val slot = slots[child.id]
            val bounds = if (slot == null) Rect(0, 0, w, h) else {
                val y0 = cy + (slot.top - .5f) * d
                val y1 = cy + (slot.bottom - .5f) * d
                val edge = maxOf(abs(y0 - cy), abs(y1 - cy))
                val half = sqrt((radius * radius - edge * edge).coerceAtLeast(0f))
                val span = half * slot.width
                val gap = d * .012f
                val left = when (slot.column) {
                    -1 -> cx - span
                    1 -> cx + gap / 2
                    else -> cx - span
                }
                val right = when (slot.column) {
                    -1 -> cx - gap / 2
                    1 -> cx + span
                    else -> cx + span
                }
                Rect(left.roundToInt(), y0.roundToInt(), right.roundToInt(), y1.roundToInt())
            }
            childBounds[child.id] = bounds
            child.measure(View.MeasureSpec.makeMeasureSpec(bounds.width().coerceAtLeast(0), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(bounds.height().coerceAtLeast(0), View.MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val rect = childBounds[child.id] ?: continue
            child.layout(rect.left, rect.top, rect.right, rect.bottom)
        }
    }
}
