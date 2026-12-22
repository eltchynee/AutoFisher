package com.autofisher.app

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private var panelView: View? = null
    private var calibrationView: FrameLayout? = null
    private lateinit var panelParams: WindowManager.LayoutParams

    private lateinit var statusTv: TextView
    private lateinit var debugTv: TextView
    private lateinit var playBtn: Button

    private val handler = Handler(Looper.getMainLooper())
    private val statusPoll = object : Runnable {
        override fun run() {
            statusTv.text = "Status: ${ScreenCaptureService.currentStatus}"
            debugTv.text = ScreenCaptureService.currentDebug
            playBtn.text = if (ScreenCaptureService.isAutoRunning) "⏸" else "▶"
            playBtn.setBackgroundColor(
                if (ScreenCaptureService.isAutoRunning) Color.parseColor("#DC2626")
                else Color.parseColor("#16A34A")
            )
            handler.postDelayed(this, 120L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        showFloatingPanel()
        handler.post(statusPoll)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showFloatingPanel() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 12, 18, 12)
            background = GradientDrawable().apply {
                setColor(Color.argb(220, 15, 23, 42))
                cornerRadius = 24f
                setStroke(2, Color.parseColor("#38BDF8"))
            }
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        playBtn = Button(this).apply {
            text = "▶"
            setTextColor(Color.WHITE)
            textSize = 14f
            setBackgroundColor(Color.parseColor("#16A34A"))
            setPadding(0, 0, 0, 0)
            setOnClickListener {
                val i = Intent(this@OverlayService, ScreenCaptureService::class.java)
                    .setAction(ScreenCaptureService.ACTION_TOGGLE_RUN)
                startService(i)
            }
        }
        row.addView(playBtn, LinearLayout.LayoutParams(92, 74))

        val calBtn = Button(this).apply {
            text = "⚙"
            setTextColor(Color.WHITE)
            textSize = 14f
            setBackgroundColor(Color.parseColor("#334155"))
            setPadding(0, 0, 0, 0)
            setOnClickListener { openCalibrationOverlay() }
        }
        row.addView(calBtn, LinearLayout.LayoutParams(92, 74).apply { leftMargin = 8 })

        val closeBtn = Button(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 13f
            setBackgroundColor(Color.parseColor("#475569"))
            setPadding(0, 0, 0, 0)
            setOnClickListener {
                startService(
                    Intent(this@OverlayService, ScreenCaptureService::class.java)
                        .setAction(ScreenCaptureService.ACTION_STOP)
                )
                stopSelf()
            }
        }
        row.addView(closeBtn, LinearLayout.LayoutParams(82, 74).apply { leftMargin = 8 })

        root.addView(row)

        statusTv = TextView(this).apply {
            text = "Status: SIAP"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 11f
            setPadding(0, 6, 0, 0)
        }
        root.addView(statusTv)

        debugTv = TextView(this).apply {
            text = "Ikan:- Bar:-"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 10f
        }
        root.addView(debugTv)

        panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 16
            y = 72
        }

        // Memungkinkan panel digeser dengan menahan area teks
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        root.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY
                    startX = panelParams.x; startY = panelParams.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    panelParams.x = startX + (ev.rawX - downX).toInt()
                    panelParams.y = startY + (ev.rawY - downY).toInt()
                    wm.updateViewLayout(root, panelParams)
                    true
                }
                else -> false
            }
        }

        panelView = root
        wm.addView(root, panelParams)
    }

    private fun openCalibrationOverlay() {
        if (calibrationView != null) return
        if (ScreenCaptureService.isAutoRunning) {
            startService(
                Intent(this, ScreenCaptureService::class.java)
                    .setAction(ScreenCaptureService.ACTION_TOGGLE_RUN)
            )
        }

        val container = FrameLayout(this)
        val drawView = CalibrationDrawView(this, AppConfig.load(this))
        container.addView(
            drawView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(210, 15, 23, 42))
            setPadding(20, 12, 20, 12)
        }

        val info = TextView(this).apply {
            text = "Geser lingkaran ke tombol Mancing & kotak ke kolom air minigame"
            setTextColor(Color.WHITE)
            textSize = 11f
            setPadding(0, 0, 14, 0)
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }
        bar.addView(info)

        val saveBtn = Button(this).apply {
            text = "Simpan"
            setTextColor(Color.WHITE)
            textSize = 12f
            setBackgroundColor(Color.parseColor("#16A34A"))
            setOnClickListener {
                val updated = drawView.toAppConfig()
                AppConfig.save(this@OverlayService, updated)
                ScreenCaptureService.config = updated
                closeCalibrationOverlay()
            }
        }
        bar.addView(saveBtn)

        val resetBtn = Button(this).apply {
            text = "Reset"
            setTextColor(Color.WHITE)
            textSize = 12f
            setBackgroundColor(Color.parseColor("#D97706"))
            setOnClickListener {
                val reset = AppConfig.resetCoordinates(this@OverlayService)
                drawView.applyConfig(reset)
                ScreenCaptureService.config = reset
            }
        }
        bar.addView(resetBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = 8 })

        val cancelBtn = Button(this).apply {
            text = "Tutup"
            setTextColor(Color.WHITE)
            textSize = 12f
            setBackgroundColor(Color.parseColor("#475569"))
            setOnClickListener { closeCalibrationOverlay() }
        }
        bar.addView(cancelBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = 8 })

        container.addView(
            bar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        calibrationView = container
        wm.addView(container, params)
    }

    private fun closeCalibrationOverlay() {
        calibrationView?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        calibrationView = null
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        closeCalibrationOverlay()
        panelView?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        panelView = null
        super.onDestroy()
    }

    private class CalibrationDrawView(context: Context, initial: AppConfig) : View(context) {
        private var cfg = initial
        private var btnX = initial.btnX
        private var btnY = initial.btnY
        private var tLeft = initial.trackLeft
        private var tTop = initial.trackTop
        private var tRight = initial.trackRight
        private var tBottom = initial.trackBottom

        private enum class DragMode { NONE, BTN, TRACK_MOVE, TRACK_TL, TRACK_BR }
        private var dragMode = DragMode.NONE
        private var lastX = 0f
        private var lastY = 0f

        private val bgPaint = Paint().apply { color = Color.argb(65, 0, 0, 0) }
        private val trackFillPaint = Paint().apply { color = Color.argb(60, 34, 197, 94) }
        private val trackStrokePaint = Paint().apply {
            color = Color.parseColor("#22C55E")
            style = Paint.Style.STROKE
            strokeWidth = 5f
        }
        private val handlePaint = Paint().apply { color = Color.parseColor("#FACC15") }
        private val btnPaint = Paint().apply {
            color = Color.argb(90, 56, 189, 248)
            style = Paint.Style.FILL
        }
        private val btnStrokePaint = Paint().apply {
            color = Color.parseColor("#38BDF8")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 28f
            textAlign = Paint.Align.CENTER
        }

        fun applyConfig(newCfg: AppConfig) {
            cfg = newCfg
            btnX = newCfg.btnX
            btnY = newCfg.btnY
            tLeft = newCfg.trackLeft
            tTop = newCfg.trackTop
            tRight = newCfg.trackRight
            tBottom = newCfg.trackBottom
            invalidate()
        }

        fun toAppConfig(): AppConfig = cfg.copy(
            btnX = btnX.coerceIn(0.05f, 0.98f),
            btnY = btnY.coerceIn(0.05f, 0.98f),
            trackLeft = tLeft.coerceIn(0.02f, 0.92f),
            trackTop = tTop.coerceIn(0.02f, 0.85f),
            trackRight = tRight.coerceIn(tLeft + 0.025f, 0.98f),
            trackBottom = tBottom.coerceIn(tTop + 0.15f, 0.98f)
        )

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            canvas.drawRect(0f, 0f, w, h, bgPaint)

            val rect = RectF(tLeft * w, tTop * h, tRight * w, tBottom * h)
            canvas.drawRect(rect, trackFillPaint)
            canvas.drawRect(rect, trackStrokePaint)
            canvas.drawCircle(rect.left, rect.top, 22f, handlePaint)
            canvas.drawCircle(rect.right, rect.bottom, 22f, handlePaint)
            canvas.drawText("Kolom", rect.centerX(), rect.top - 14f, textPaint)

            val bx = btnX * w
            val by = btnY * h
            val r = minOf(w, h) * 0.075f
            canvas.drawCircle(bx, by, r, btnPaint)
            canvas.drawCircle(bx, by, r, btnStrokePaint)
            canvas.drawCircle(bx, by, 8f, handlePaint)
            canvas.drawText("Tombol", bx, by - r - 12f, textPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)
            val x = event.x
            val y = event.y

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val tlx = tLeft * w; val tly = tTop * h
                    val brx = tRight * w; val bry = tBottom * h
                    val bx = btnX * w; val by = btnY * h
                    dragMode = when {
                        hypot(x - bx, y - by) < 95f -> DragMode.BTN
                        hypot(x - tlx, y - tly) < 55f -> DragMode.TRACK_TL
                        hypot(x - brx, y - bry) < 55f -> DragMode.TRACK_BR
                        x in tlx..brx && y in tly..bry -> DragMode.TRACK_MOVE
                        else -> DragMode.NONE
                    }
                    lastX = x; lastY = y
                    return dragMode != DragMode.NONE
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (x - lastX) / w
                    val dy = (y - lastY) / h
                    when (dragMode) {
                        DragMode.BTN -> {
                            btnX = (btnX + dx).coerceIn(0.05f, 0.98f)
                            btnY = (btnY + dy).coerceIn(0.05f, 0.98f)
                        }
                        DragMode.TRACK_TL -> {
                            tLeft = (tLeft + dx).coerceIn(0.02f, tRight - 0.025f)
                            tTop = (tTop + dy).coerceIn(0.02f, tBottom - 0.15f)
                        }
                        DragMode.TRACK_BR -> {
                            tRight = (tRight + dx).coerceIn(tLeft + 0.025f, 0.98f)
                            tBottom = (tBottom + dy).coerceIn(tTop + 0.15f, 0.98f)
                        }
                        DragMode.TRACK_MOVE -> {
                            val tw = tRight - tLeft
                            val th = tBottom - tTop
                            tLeft = (tLeft + dx).coerceIn(0.02f, 0.98f - tw)
                            tTop = (tTop + dy).coerceIn(0.02f, 0.98f - th)
                            tRight = tLeft + tw
                            tBottom = tTop + th
                        }
                        DragMode.NONE -> Unit
                    }
                    lastX = x; lastY = y
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragMode = DragMode.NONE
                    return true
                }
            }
            return false
        }
    }
}
