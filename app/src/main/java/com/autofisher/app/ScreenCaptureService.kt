package com.autofisher.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat

class ScreenCaptureService : Service() {

    enum class BotState {
        IDLE, CASTING, WAITING, WAIT_MINIGAME, MINIGAME, WAIT_POPUP, COOLDOWN
    }

    companion object {
        const val ACTION_START = "com.autofisher.app.START_CAPTURE"
        const val ACTION_STOP = "com.autofisher.app.STOP_CAPTURE"
        const val ACTION_TOGGLE_RUN = "com.autofisher.app.TOGGLE_RUN"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "data"

        private const val CHANNEL_ID = "autofisher_capture_ch"
        private const val NOTIF_ID = 1001
        private const val MIN_FRAME_INTERVAL_MS = 28L

        @Volatile
        var isServiceAlive = false

        @Volatile
        var isAutoRunning = false

        @Volatile
        var currentStatus = "SIAP"

        @Volatile
        var currentDebug = "Ikan:- Bar:-"

        @Volatile
        var config: AppConfig = AppConfig()

        fun getRealScreenSize(wm: WindowManager): Pair<Int, Int> {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val b = wm.currentWindowMetrics.bounds
                b.width() to b.height()
            } else {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(dm)
                dm.widthPixels to dm.heightPixels
            }
        }
    }

    private lateinit var wm: WindowManager
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var reusableBitmap: Bitmap? = null

    private var curWidth = 0
    private var curHeight = 0

    private val detector = GameDetector()
    private val minigameController = MinigameController()

    private var state = BotState.IDLE
    private var stateEnteredMs = 0L
    private var lastFrameMs = 0L
    private var fpsCounter = 0
    private var fpsTimerMs = 0L
    private var currentFps = 0

    private var biteConfirmFrames = 0
    private var baselineFrames = 0
    private var baseLumSum = 0f
    private var baseWhiteSum = 0f
    private var baselineAvgLum = 0f
    private var baselineWhiteRatio = 0f

    private var minigameLostSinceMs = 0L
    private var popupSeenSinceMs = 0L
    private var popupCloseRetries = 0
    private var castFinishedMs = 0L
    private var isActionBusy = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        config = AppConfig.load(this)
        captureThread = HandlerThread("AutoFisherCapture").apply { start() }
        captureHandler = Handler(captureThread!!.looper)
        isServiceAlive = true
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                isAutoRunning = false
                TouchAccessibilityService.instance?.releaseHold()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_RUN -> {
                config = AppConfig.load(this)
                isAutoRunning = !isAutoRunning
                if (isAutoRunning) {
                    resetBotState(BotState.IDLE)
                    currentStatus = "MULAI"
                } else {
                    TouchAccessibilityService.instance?.releaseHold()
                    minigameController.reset()
                    currentStatus = "JEDA"
                    currentDebug = "Auto berhenti"
                }
                return START_STICKY
            }
            ACTION_START -> {
                startForegroundCompat()
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1)
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_DATA)
                }
                if (data != null && mediaProjection == null) {
                    val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    mediaProjection = mpm.getMediaProjection(resultCode, data)
                    mediaProjection?.registerCallback(projectionCallback, captureHandler)
                    setupOrResizeVirtualDisplay()
                    currentStatus = "SIAP"
                    currentDebug = "Tekan Play di overlay"
                }
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        captureHandler?.post {
            val (dw, dh) = getRealScreenSize(wm)
            if (mediaProjection != null && (dw != curWidth || dh != curHeight)) {
                setupOrResizeVirtualDisplay()
            }
        }
    }

    private fun startForegroundCompat() {
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AutoFisher Aktif")
            .setContentText("Layanan analisis layar berjalan di latar belakang")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID,
            "AutoFisher Capture",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(ch)
    }

    private fun setupOrResizeVirtualDisplay() {
        val mp = mediaProjection ?: return
        val (dw, dh) = getRealScreenSize(wm)
        if (dw <= 0 || dh <= 0) return

        curWidth = dw
        curHeight = dh
        val dpi = resources.displayMetrics.densityDpi

        val oldReader = imageReader
        val newReader = ImageReader.newInstance(dw, dh, PixelFormat.RGBA_8888, 2)
        newReader.setOnImageAvailableListener({ r -> processLatestImage(r) }, captureHandler)
        imageReader = newReader

        val existingVd = virtualDisplay
        if (existingVd != null) {
            // Aman untuk Android 14+: resize & ganti surface tanpa memanggil createVirtualDisplay ulang
            existingVd.resize(dw, dh, dpi)
            existingVd.surface = newReader.surface
        } else {
            virtualDisplay = mp.createVirtualDisplay(
                "AutoFisherDisplay",
                dw,
                dh,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                newReader.surface,
                null,
                captureHandler
            )
        }

        oldReader?.close()
    }

    private fun resetBotState(newState: BotState) {
        state = newState
        stateEnteredMs = SystemClock.elapsedRealtime()
        biteConfirmFrames = 0
        minigameLostSinceMs = 0L
        popupSeenSinceMs = 0L
        if (newState == BotState.WAITING) {
            baselineFrames = 0
            baseLumSum = 0f
            baseWhiteSum = 0f
            baselineAvgLum = 0f
            baselineWhiteRatio = 0f
        }
        if (newState == BotState.MINIGAME) {
            minigameController.reset()
        }
    }

    private fun processLatestImage(reader: ImageReader) {
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return

        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameMs < MIN_FRAME_INTERVAL_MS) return
            lastFrameMs = now

            fpsCounter++
            if (now - fpsTimerMs >= 1000L) {
                currentFps = fpsCounter
                fpsCounter = 0
                fpsTimerMs = now
            }

            if (!isAutoRunning) return

            val touch = TouchAccessibilityService.instance
            if (touch == null) {
                currentStatus = "ERROR"
                currentDebug = "Aksesibilitas mati!"
                return
            }

            val imgW = image.width
            val imgH = image.height
            if (imgW < imgH) {
                currentStatus = "LANDSCAPE"
                currentDebug = "Buka game mode miring"
                return
            }

            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * imgW
            val bufWidth = imgW + rowPadding / pixelStride

            if (reusableBitmap == null ||
                reusableBitmap!!.width != bufWidth ||
                reusableBitmap!!.height != imgH
            ) {
                reusableBitmap?.recycle()
                reusableBitmap = Bitmap.createBitmap(bufWidth, imgH, Bitmap.Config.ARGB_8888)
            }
            buffer.rewind()
            reusableBitmap!!.copyPixelsFromBuffer(buffer)

            val bmp = reusableBitmap ?: return
            val cfg = config
            val bx = cfg.btnX * imgW
            val by = cfg.btnY * imgH

            runStateMachine(bmp, imgW, imgH, bx, by, cfg, touch, now)
        } finally {
            image.close()
        }
    }

    private fun runStateMachine(
        bmp: Bitmap,
        w: Int,
        h: Int,
        bx: Float,
        by: Float,
        cfg: AppConfig,
        touch: TouchAccessibilityService,
        now: Long
    ) {
        when (state) {
            BotState.IDLE -> {
                currentStatus = "SIAP"
                val mg = detector.analyzeMinigame(bmp, w, h, cfg)
                if (mg.visible) {
                    resetBotState(BotState.MINIGAME)
                    return
                }
                if (detector.isCatchPopupVisible(bmp, w, h)) {
                    popupSeenSinceMs = now
                    resetBotState(BotState.WAIT_POPUP)
                    return
                }
                val btn = detector.analyzeButton(bmp, w, h, cfg)
                if (!isActionBusy && now - stateEnteredMs > 380L && detector.isIdleButton(btn)) {
                    isActionBusy = true
                    currentStatus = "LEMPAR"
                    currentDebug = "Tahan ${cfg.castHoldMs}ms"
                    resetBotState(BotState.CASTING)
                    touch.holdFor(bx, by, cfg.castHoldMs) {
                        castFinishedMs = SystemClock.elapsedRealtime()
                        isActionBusy = false
                    }
                } else {
                    currentDebug = "Cek tombol (${currentFps}fps)"
                }
            }

            BotState.CASTING -> {
                currentStatus = "LEMPAR"
                if (!isActionBusy && castFinishedMs > 0L && now - castFinishedMs > 1050L) {
                    resetBotState(BotState.WAITING)
                }
            }

            BotState.WAITING -> {
                currentStatus = "TUNGGU"
                val mg = detector.analyzeMinigame(bmp, w, h, cfg)
                if (mg.visible) {
                    resetBotState(BotState.MINIGAME)
                    return
                }
                if (detector.isCatchPopupVisible(bmp, w, h)) {
                    resetBotState(BotState.WAIT_POPUP)
                    return
                }

                val btn = detector.analyzeButton(bmp, w, h, cfg)

                // Ambil baseline kecerahan tombol "Tunggu..." dari 4 frame awal
                if (baselineFrames < 4) {
                    baseLumSum += btn.avgLum
                    baseWhiteSum += btn.whiteRatio
                    baselineFrames++
                    baselineAvgLum = baseLumSum / baselineFrames
                    baselineWhiteRatio = baseWhiteSum / baselineFrames
                    currentDebug = "Baseline..."
                    return
                }

                val lumJump = btn.avgLum - baselineAvgLum
                val whiteJump = btn.whiteRatio - baselineWhiteRatio
                val biteSignal =
                    (lumJump > cfg.biteDeltaLum && whiteJump > 0.035f) ||
                    (btn.centerWhiteRatio > 0.34f && whiteJump > 0.020f) ||
                    (btn.avgLum > 170f && btn.whiteRatio > 0.16f)

                if (biteSignal) {
                    biteConfirmFrames++
                    if (biteConfirmFrames >= 2 && !isActionBusy) {
                        isActionBusy = true
                        currentStatus = "TARIK!"
                        currentDebug = "dLum=${lumJump.toInt()} W=${(btn.whiteRatio * 100).toInt()}%"
                        resetBotState(BotState.WAIT_MINIGAME)
                        touch.tap(bx, by, 55L) {
                            isActionBusy = false
                        }
                    }
                } else {
                    biteConfirmFrames = 0
                    currentDebug = "dLum=${lumJump.toInt()} !:${(btn.centerWhiteRatio * 100).toInt()}% ${currentFps}fps"
                }

                if (now - stateEnteredMs > 28_000L) {
                    resetBotState(BotState.IDLE)
                }
            }

            BotState.WAIT_MINIGAME -> {
                currentStatus = "BUKA MG"
                val mg = detector.analyzeMinigame(bmp, w, h, cfg)
                if (mg.visible) {
                    resetBotState(BotState.MINIGAME)
                    return
                }
                if (detector.isCatchPopupVisible(bmp, w, h)) {
                    resetBotState(BotState.WAIT_POPUP)
                    return
                }
                if (now - stateEnteredMs > 2800L) {
                    resetBotState(BotState.IDLE)
                }
            }

            BotState.MINIGAME -> {
                currentStatus = "MINIGAME"
                val mg = detector.analyzeMinigame(bmp, w, h, cfg)
                if (mg.visible) {
                    minigameLostSinceMs = 0L
                    val hold = minigameController.update(mg, now, cfg)
                    touch.setHold(hold, bx, by)
                    val fy = (minigameController.getLastFishY() * 100).toInt()
                    val gt = (mg.greenTopNorm * 100).toInt()
                    val gb = (mg.greenBottomNorm * 100).toInt()
                    val act = if (hold) "TAHAN" else "LEPAS"
                    val fTag = if (mg.fishDetected) "ok" else "pred"
                    currentDebug = "Ikan:${fy}%($fTag) [$gt-$gb] $act ${currentFps}fps"
                } else {
                    if (minigameLostSinceMs == 0L) minigameLostSinceMs = now
                    if (now - minigameLostSinceMs >= 380L) {
                        touch.releaseHold()
                        popupCloseRetries = 0
                        resetBotState(BotState.WAIT_POPUP)
                    }
                }
            }

            BotState.WAIT_POPUP -> {
                currentStatus = "HASIL"
                val popupVisible = detector.isCatchPopupVisible(bmp, w, h)
                if (popupVisible) {
                    if (popupSeenSinceMs == 0L) popupSeenSinceMs = now
                    // Beri jeda 650ms supaya muncul "Ketuk di mana saja untuk menutup"
                    if (!isActionBusy && now - popupSeenSinceMs >= 650L) {
                        isActionBusy = true
                        currentDebug = "Tutup pop-up"
                        val px = cfg.popupTapX * w
                        val py = cfg.popupTapY * h
                        touch.tap(px, py, 55L) {
                            isActionBusy = false
                        }
                        resetBotState(BotState.COOLDOWN)
                    }
                } else {
                    currentDebug = "Menunggu pop-up..."
                    if (now - stateEnteredMs > 5500L) {
                        resetBotState(BotState.IDLE)
                    }
                }
            }

            BotState.COOLDOWN -> {
                currentStatus = "ULANG"
                if (now - stateEnteredMs >= 1150L) {
                    if (detector.isCatchPopupVisible(bmp, w, h) && popupCloseRetries < 3 && !isActionBusy) {
                        popupCloseRetries++
                        isActionBusy = true
                        touch.tap(cfg.popupTapX * w, cfg.popupTapY * h, 55L) {
                            isActionBusy = false
                        }
                        stateEnteredMs = now
                    } else {
                        popupCloseRetries = 0
                        resetBotState(BotState.IDLE)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        isServiceAlive = false
        isAutoRunning = false
        TouchAccessibilityService.instance?.releaseHold()
        try {
            virtualDisplay?.release()
            imageReader?.close()
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        reusableBitmap?.recycle()
        reusableBitmap = null
        captureThread?.quitSafely()
        super.onDestroy()
    }
}
