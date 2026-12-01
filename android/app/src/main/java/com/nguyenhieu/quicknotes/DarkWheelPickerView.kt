package com.nguyenhieu.quicknotes

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Custom borderless 24h vertical wheel picker (Things 3 / Apple minimalist style).
 * Completely immune to Samsung One UI NumberPicker theme overrides.
 */
class DarkWheelPickerView(
    context: Context,
    private val minValue: Int,
    private val maxValue: Int,
    initialValue: Int
) : View(context) {

    private val rangeCount: Int = (maxValue - minValue + 1).coerceAtLeast(1)
    private val density: Float = resources.displayMetrics.density
    private val itemHeightPx: Float = 46f * density
    private val touchSlop: Float = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val minFlingVel: Int = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVel: Int = ViewConfiguration.get(context).scaledMaximumFlingVelocity

    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null

    private var scrollOffsetPx: Float = ((initialValue - minValue).coerceIn(0, rangeCount - 1)) * itemHeightPx
    private var lastTouchY: Float = 0f
    private var downTouchY: Float = 0f
    private var isDragging: Boolean = false
    private var lastTickIndex: Int = initialValue

    var onValueChanged: ((Int) -> Unit)? = null
    var onCenterTap: (() -> Unit)? = null

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }

    var value: Int
        get() {
            val rawIdx = (scrollOffsetPx / itemHeightPx).roundToInt()
            return minValue + floorMod(rawIdx, rangeCount)
        }
        set(newVal) {
            scroller.forceFinished(true)
            val clamped = newVal.coerceIn(minValue, maxValue)
            scrollOffsetPx = (clamped - minValue) * itemHeightPx
            lastTickIndex = clamped
            invalidate()
        }

    private fun floorMod(a: Int, m: Int): Int {
        val r = a % m
        return if (r < 0) r + m else r
    }

    private fun hapticStep() {
        try {
            val vib: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vib?.vibrate(VibrationEffect.createOneShot(6L, 48))
        } catch (_: Throwable) {
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = (76f * density).roundToInt()
        val desiredH = (itemHeightPx * 3f).roundToInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val exactIndex = scrollOffsetPx / itemHeightPx
        val baseIndex = kotlin.math.floor(exactIndex.toDouble()).toInt()

        for (offset in -2..2) {
            val idx = baseIndex + offset
            val dist = idx - exactIndex
            val yCenter = cy + dist * itemHeightPx
            val absDist = abs(dist)
            if (absDist > 1.75f) continue

            val t = (1f - (absDist / 1.35f)).coerceIn(0f, 1f)
            val textSp = 27f + (37f - 27f) * (t * t)
            textPaint.textSize = textSp * resources.displayMetrics.scaledDensity

            val alpha = (68 + (255 - 68) * (t * t)).roundToInt().coerceIn(0, 255)
            val r = (130 + (248 - 130) * t).roundToInt()
            val g = (140 + (250 - 140) * t).roundToInt()
            val b = (158 + (252 - 158) * t).roundToInt()
            textPaint.color = Color.argb(alpha, r, g, b)

            val displayVal = minValue + floorMod(idx, rangeCount)
            val label = String.format(Locale.US, "%02d", displayVal)
            val fm = textPaint.fontMetrics
            val baseline = yCenter - (fm.ascent + fm.descent) / 2f
            canvas.drawText(label, cx, baseline, textPaint)
        }
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollOffsetPx = scroller.currY.toFloat()
            notifyStepIfChanged()
            postInvalidateOnAnimation()
        }
    }

    private fun notifyStepIfChanged() {
        val cur = value
        if (cur != lastTickIndex) {
            lastTickIndex = cur
            hapticStep()
            onValueChanged?.invoke(cur)
        }
    }

    private fun snapToNearest() {
        val targetIdx = (scrollOffsetPx / itemHeightPx).roundToInt()
        val targetY = (targetIdx * itemHeightPx).roundToInt()
        val curY = scrollOffsetPx.roundToInt()
        val dy = targetY - curY
        if (dy != 0) {
            scroller.startScroll(0, curY, 0, dy, 160)
            postInvalidateOnAnimation()
        } else {
            scrollOffsetPx = targetY.toFloat()
            invalidate()
        }
        notifyStepIfChanged()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (!scroller.isFinished) scroller.abortAnimation()
                downTouchY = event.y
                lastTouchY = event.y
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = lastTouchY - event.y
                if (!isDragging && abs(event.y - downTouchY) > touchSlop) {
                    isDragging = true
                }
                if (isDragging) {
                    scrollOffsetPx += dy
                    notifyStepIfChanged()
                    invalidate()
                }
                lastTouchY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (isDragging) {
                    velocityTracker?.computeCurrentVelocity(1000, maxFlingVel.toFloat())
                    val vy = velocityTracker?.yVelocity?.toInt() ?: 0
                    if (abs(vy) >= minFlingVel) {
                        val curY = scrollOffsetPx.roundToInt()
                        // Project fling distance cleanly onto exact itemHeightPx multiple
                        scroller.fling(0, curY, 0, -vy, 0, 0, Int.MIN_VALUE / 2, Int.MAX_VALUE / 2)
                        val finalIdx = (scroller.finalY / itemHeightPx).roundToInt()
                        val snappedTargetY = (finalIdx * itemHeightPx).roundToInt()
                        val distSteps = abs(snappedTargetY - curY) / itemHeightPx
                        val dur = (180 + (distSteps * 38f).roundToInt()).coerceIn(180, 560)
                        scroller.forceFinished(true)
                        scroller.startScroll(0, curY, 0, snappedTargetY - curY, dur)
                        postInvalidateOnAnimation()
                    } else {
                        snapToNearest()
                    }
                } else {
                    val cy = height / 2f
                    val tapOffset = event.y - cy
                    when {
                        tapOffset < -itemHeightPx * 0.45f -> {
                            val targetY = (((scrollOffsetPx / itemHeightPx).roundToInt() - 1) * itemHeightPx).roundToInt()
                            scroller.startScroll(0, scrollOffsetPx.roundToInt(), 0, targetY - scrollOffsetPx.roundToInt(), 180)
                            postInvalidateOnAnimation()
                        }
                        tapOffset > itemHeightPx * 0.45f -> {
                            val targetY = (((scrollOffsetPx / itemHeightPx).roundToInt() + 1) * itemHeightPx).roundToInt()
                            scroller.startScroll(0, scrollOffsetPx.roundToInt(), 0, targetY - scrollOffsetPx.roundToInt(), 180)
                            postInvalidateOnAnimation()
                        }
                        else -> onCenterTap?.invoke()
                    }
                }
                velocityTracker?.recycle()
                velocityTracker = null
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                snapToNearest()
                velocityTracker?.recycle()
                velocityTracker = null
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
