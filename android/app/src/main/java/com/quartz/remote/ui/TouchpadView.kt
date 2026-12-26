package com.quartz.remote.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.quartz.remote.net.Protocol
import kotlin.math.hypot
import kotlin.math.roundToInt

class TouchpadView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface Callbacks {
        fun onMove(dx: Int, dy: Int)
        fun onButton(button: Byte, action: Byte)
        fun onScroll(dx: Int, dy: Int)
    }

    var callbacks: Callbacks? = null
    var sensitivity: Float = 1.4f

    private val density = resources.displayMetrics.density
    private val tapSlopPx = 12f * density
    private val twoFingerSlopPx = 18f * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#181C28")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2B3247")
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val dragBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A78BFA")
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#262D42")
        style = Paint.Style.FILL
    }
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(75, 167, 139, 250)
        style = Paint.Style.FILL
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#606C8A")
        textSize = 13f * density
        textAlign = Paint.Align.CENTER
    }

    private val rect = RectF()
    private val cornerRadius = 18f * density

    private var downTime = 0L
    private var lastTapUpTime = 0L
    private var maxPointers = 0
    private var totalTravel = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastEventTime = 0L
    private var lastMultiX = 0f
    private var lastMultiY = 0f
    private var isDragging = false
    private var isTouchActive = false
    private var activeTouchX = 0f
    private var activeTouchY = 0f

    private var accX = 0f
    private var accY = 0f
    private var scrollAccX = 0f
    private var scrollAccY = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = 2f * density
        rect.set(pad, pad, width - pad, height - pad)
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bgPaint)

        val step = 28f * density
        var y = step
        while (y < height - step / 2) {
            var x = step
            while (x < width - step / 2) {
                canvas.drawCircle(x, y, 1.4f * density, dotPaint)
                x += step
            }
            y += step
        }

        if (isTouchActive) {
            canvas.drawCircle(activeTouchX, activeTouchY, 26f * density, ripplePaint)
        } else {
            val cy = height / 2f
            canvas.drawText("1 палец — курсор / тап = ЛКМ", width / 2f, cy - 12f * density, hintPaint)
            canvas.drawText("2 пальца — скролл / тап = ПКМ  •  3 пальца = СКМ", width / 2f, cy + 12f * density, hintPaint)
        }

        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, if (isDragging) dragBorderPaint else borderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val now = event.eventTime
                downTime = now
                lastEventTime = now
                maxPointers = 1
                totalTravel = 0f
                lastX = event.x
                lastY = event.y
                activeTouchX = event.x
                activeTouchY = event.y
                isTouchActive = true
                accX = 0f
                accY = 0f
                scrollAccX = 0f
                scrollAccY = 0f

                if (now - lastTapUpTime < 260L) {
                    isDragging = true
                    callbacks?.onButton(Protocol.BTN_LEFT, Protocol.ACT_DOWN)
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount > maxPointers) maxPointers = event.pointerCount
                if (event.pointerCount == 2) {
                    lastMultiX = (event.getX(0) + event.getX(1)) / 2f
                    lastMultiY = (event.getY(0) + event.getY(1)) / 2f
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val now = event.eventTime
                val dt = (now - lastEventTime).coerceAtLeast(1L).toFloat()
                lastEventTime = now

                if (event.pointerCount == 1 && maxPointers == 1) {
                    val rawDx = event.x - lastX
                    val rawDy = event.y - lastY
                    lastX = event.x
                    lastY = event.y
                    activeTouchX = event.x
                    activeTouchY = event.y

                    val dist = hypot(rawDx, rawDy)
                    totalTravel += dist

                    val speedPxPerMs = dist / dt
                    val accel = (1f + (speedPxPerMs * 0.45f)).coerceIn(1f, 2.8f)
                    val scale = (sensitivity * accel) / (density * 0.65f)

                    accX += rawDx * scale
                    accY += rawDy * scale

                    val sendX = accX.roundToInt()
                    val sendY = accY.roundToInt()
                    if (sendX != 0 || sendY != 0) {
                        accX -= sendX
                        accY -= sendY
                        callbacks?.onMove(sendX, sendY)
                    }
                    invalidate()
                } else if (event.pointerCount >= 2) {
                    val cx = (event.getX(0) + event.getX(1)) / 2f
                    val cy = (event.getY(0) + event.getY(1)) / 2f
                    val dx = cx - lastMultiX
                    val dy = cy - lastMultiY
                    lastMultiX = cx
                    lastMultiY = cy
                    activeTouchX = cx
                    activeTouchY = cy

                    totalTravel += hypot(dx, dy)

                    scrollAccX += dx / (8f * density)
                    scrollAccY += dy / (6f * density)

                    val sx = scrollAccX.roundToInt()
                    val sy = scrollAccY.roundToInt()
                    if (sx != 0 || sy != 0) {
                        scrollAccX -= sx
                        scrollAccY -= sy
                        callbacks?.onScroll(sx, sy)
                    }
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val duration = event.eventTime - downTime
                if (isDragging) {
                    isDragging = false
                    callbacks?.onButton(Protocol.BTN_LEFT, Protocol.ACT_UP)
                    lastTapUpTime = 0L
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    when {
                        maxPointers == 1 && duration < 210L && totalTravel < tapSlopPx -> {
                            callbacks?.onButton(Protocol.BTN_LEFT, Protocol.ACT_CLICK)
                            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            lastTapUpTime = event.eventTime
                        }
                        maxPointers == 2 && duration < 260L && totalTravel < twoFingerSlopPx -> {
                            callbacks?.onButton(Protocol.BTN_RIGHT, Protocol.ACT_CLICK)
                            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                        maxPointers >= 3 && duration < 280L && totalTravel < twoFingerSlopPx * 1.3f -> {
                            callbacks?.onButton(Protocol.BTN_MIDDLE, Protocol.ACT_CLICK)
                            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                    }
                }
                isTouchActive = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
