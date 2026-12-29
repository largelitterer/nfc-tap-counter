package com.nfccounter.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Lightweight custom View that draws a crisp 12-segment circular progress ring
 * around the main tap counter.
 */
class ProgressRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val strokeWidthPx = 11f * density
    private val innerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = context.getColor(R.color.bg_surface)
    }
    private val innerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = context.getColor(R.color.border_subtle)
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx
        strokeCap = Paint.Cap.ROUND
        color = context.getColor(R.color.ring_track)
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx
        strokeCap = Paint.Cap.ROUND
        color = context.getColor(R.color.ring_progress)
    }
    private val completeColor = context.getColor(R.color.success)
    private val normalProgressColor = context.getColor(R.color.ring_progress)
    private val arcRect = RectF()

    private var filledSegments: Int = 0

    fun setCount(count: Int) {
        val clamped = count.coerceIn(0, TapCounterEngine.TAPS_PER_ROUND)
        if (filledSegments != clamped) {
            filledSegments = clamped
            progressPaint.color = if (clamped == TapCounterEngine.TAPS_PER_ROUND) {
                completeColor
            } else {
                normalProgressColor
            }
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val size = minOf(w, h)
        val halfStroke = strokeWidthPx / 2f
        val pad = halfStroke + 6f * density

        val cx = w / 2f
        val cy = h / 2f
        val outerRadius = (size / 2f) - pad
        val innerRadius = outerRadius - strokeWidthPx * 1.45f

        if (innerRadius > 0f) {
            canvas.drawCircle(cx, cy, innerRadius, innerFillPaint)
            canvas.drawCircle(cx, cy, innerRadius, innerBorderPaint)
        }

        arcRect.set(
            cx - outerRadius,
            cy - outerRadius,
            cx + outerRadius,
            cy + outerRadius
        )

        val totalSegments = TapCounterEngine.TAPS_PER_ROUND
        val gapDegrees = 7f
        val sweepDegrees = (360f / totalSegments) - gapDegrees
        val startOffset = -90f + (gapDegrees / 2f)

        for (i in 0 until totalSegments) {
            val startAngle = startOffset + i * (360f / totalSegments)
            val paint = if (i < filledSegments) progressPaint else trackPaint
            canvas.drawArc(arcRect, startAngle, sweepDegrees, false, paint)
        }
    }
}
