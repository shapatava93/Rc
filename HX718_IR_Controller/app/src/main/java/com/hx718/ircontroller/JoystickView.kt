package com.hx718.ircontroller

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class JoystickView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var isThrottleMode: Boolean = false
    var onMoveListener: ((xNorm: Float, yNorm: Float) -> Unit)? = null

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#263238")
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#546E7A")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00BCD4")
        style = Paint.Style.FILL
    }

    private var centerX = 0f
    private var centerY = 0f
    private var baseRadius = 0f
    private var knobRadius = 0f
    private var knobX = 0f
    private var knobY = 0f
    private var initialized = false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        centerX = w / 2f
        centerY = h / 2f
        val size = min(w, h).toFloat()
        baseRadius = size * 0.40f
        knobRadius = size * 0.16f
        resetKnob()
        initialized = true
    }

    private fun resetKnob() {
        knobX = centerX
        knobY = if (isThrottleMode) centerY + baseRadius else centerY
        notifyListener()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!initialized) return
        canvas.drawCircle(centerX, centerY, baseRadius, basePaint)
        canvas.drawCircle(centerX, centerY, baseRadius, ringPaint)
        canvas.drawCircle(knobX, knobY, knobRadius, knobPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (isThrottleMode) {
                    knobX = centerX
                    knobY = event.y.coerceIn(centerY - baseRadius, centerY + baseRadius)
                } else {
                    val dx = event.x - centerX
                    val dy = event.y - centerY
                    val dist = sqrt(dx * dx + dy * dy)
                    if (dist <= baseRadius) {
                        knobX = event.x
                        knobY = event.y
                    } else {
                        val angle = atan2(dy, dx)
                        knobX = centerX + cos(angle) * baseRadius
                        knobY = centerY + sin(angle) * baseRadius
                    }
                }
                notifyListener()
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!isThrottleMode) {
                    knobX = centerX
                    knobY = centerY
                    notifyListener()
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    fun setZeroThrottle() {
        if (isThrottleMode) {
            knobX = centerX
            knobY = centerY + baseRadius
            notifyListener()
            invalidate()
        }
    }

    private fun notifyListener() {
        if (baseRadius <= 0f) return
        val xNorm = ((knobX - centerX) / baseRadius).coerceIn(-1f, 1f)
        val yNorm = if (isThrottleMode) {
            // 0.0 at bottom, 1.0 at top
            ((centerY + baseRadius - knobY) / (2f * baseRadius)).coerceIn(0f, 1f)
        } else {
            // -1.0 at bottom, +1.0 at top
            ((centerY - knobY) / baseRadius).coerceIn(-1f, 1f)
        }
        onMoveListener?.invoke(xNorm, yNorm)
    }
}
