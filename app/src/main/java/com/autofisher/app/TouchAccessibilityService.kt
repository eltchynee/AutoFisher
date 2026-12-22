package com.autofisher.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

class TouchAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: TouchAccessibilityService? = null
            private set

        private const val HOLD_SLICE_MS = 42L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var desiredHold = false
    private var strokeInFlight = false
    private var activeStroke: GestureDescription.StrokeDescription? = null
    private var lastDispatchMs = 0L
    private var holdX = 0f
    private var holdY = 0f
    private var lastStrokeX = 0f
    private var lastStrokeY = 0f
    private var wobble = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Tidak membaca node layar; semua analisis lewat MediaProjection
    }

    override fun onInterrupt() {
        releaseHold()
    }

    override fun onDestroy() {
        releaseHold()
        if (instance == this) instance = null
        super.onDestroy()
    }

    fun setHold(hold: Boolean, x: Float, y: Float) {
        handler.post {
            holdX = x
            holdY = y
            desiredHold = hold

            // Watchdog anti-deadlock bila OEM drop callback
            if (strokeInFlight && SystemClock.elapsedRealtime() - lastDispatchMs > 240L) {
                strokeInFlight = false
                activeStroke = null
            }

            if (hold) {
                if (!strokeInFlight) {
                    dispatchHoldSlice(activeStroke != null)
                }
            } else {
                if (!strokeInFlight && activeStroke != null) {
                    finishActiveStroke()
                }
            }
        }
    }

    fun releaseHold() {
        handler.post {
            desiredHold = false
            if (!strokeInFlight && activeStroke != null) {
                finishActiveStroke()
            } else if (SystemClock.elapsedRealtime() - lastDispatchMs > 240L) {
                strokeInFlight = false
                activeStroke = null
            }
        }
    }

    private fun makeHoldPath(isContinuation: Boolean): Path {
        wobble = !wobble
        val endX = holdX + if (wobble) 1f else 0f
        val endY = holdY
        val startX = if (isContinuation) lastStrokeX else holdX
        val startY = if (isContinuation) lastStrokeY else holdY
        lastStrokeX = endX
        lastStrokeY = endY
        return Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
    }

    private fun dispatchHoldSlice(isContinuation: Boolean) {
        val canContinue = isContinuation && activeStroke != null
        val path = makeHoldPath(canContinue)
        val stroke = if (canContinue) {
            try {
                activeStroke!!.continueStroke(path, 0L, HOLD_SLICE_MS, true)
            } catch (_: Exception) {
                GestureDescription.StrokeDescription(makeHoldPath(false), 0L, HOLD_SLICE_MS, true)
            }
        } else {
            GestureDescription.StrokeDescription(path, 0L, HOLD_SLICE_MS, true)
        }

        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        strokeInFlight = true
        activeStroke = stroke
        lastDispatchMs = SystemClock.elapsedRealtime()

        val ok = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                strokeInFlight = false
                if (desiredHold) {
                    dispatchHoldSlice(true)
                } else if (activeStroke != null) {
                    finishActiveStroke()
                }
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                strokeInFlight = false
                activeStroke = null
                if (desiredHold) {
                    handler.postDelayed({
                        if (desiredHold && !strokeInFlight) dispatchHoldSlice(false)
                    }, 8L)
                }
            }
        }, handler)

        if (!ok) {
            strokeInFlight = false
            activeStroke = null
        }
    }

    private fun finishActiveStroke() {
        val prev = activeStroke ?: return
        activeStroke = null
        val path = Path().apply {
            moveTo(lastStrokeX, lastStrokeY)
            lineTo(lastStrokeX, lastStrokeY)
        }
        val endStroke = try {
            prev.continueStroke(path, 0L, 6L, false)
        } catch (_: Exception) {
            return
        }
        val gesture = GestureDescription.Builder().addStroke(endStroke).build()
        strokeInFlight = true
        lastDispatchMs = SystemClock.elapsedRealtime()
        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                strokeInFlight = false
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                strokeInFlight = false
            }
        }, handler)
    }

    fun tap(x: Float, y: Float, durationMs: Long = 55L, onDone: (() -> Unit)? = null) {
        holdFor(x, y, durationMs, onDone)
    }

    fun holdFor(x: Float, y: Float, durationMs: Long, onDone: (() -> Unit)? = null) {
        handler.post {
            desiredHold = false
            activeStroke = null
            strokeInFlight = true
            lastDispatchMs = SystemClock.elapsedRealtime()
            lastStrokeX = x + 1f
            lastStrokeY = y

            val path = Path().apply {
                moveTo(x, y)
                lineTo(x + 1f, y)
            }
            val dur = durationMs.coerceIn(10L, 5000L)
            val stroke = GestureDescription.StrokeDescription(path, 0L, dur, false)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()

            val ok = dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    strokeInFlight = false
                    onDone?.invoke()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    strokeInFlight = false
                    onDone?.invoke()
                }
            }, handler)

            if (!ok) {
                strokeInFlight = false
                onDone?.invoke()
            }
        }
    }
}
