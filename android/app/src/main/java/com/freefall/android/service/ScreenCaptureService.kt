package com.freefall.android.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
import android.util.Log
import androidx.core.app.NotificationCompat
import com.freefall.android.FreefallApplication
import com.freefall.android.MainActivity
import com.freefall.android.R
import com.freefall.android.data.FeedKind
import com.freefall.android.protocol.FrameMapper
import com.freefall.android.protocol.FrameMeta
import com.freefall.android.protocol.SafetyGate
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * Foreground MediaProjection service providing:
 * 1. Downscaled JPEG streaming (`kind=1`) for Remote Brain mode (unchanged protocol v1).
 * 2. Local-only single-frame `Bitmap` snapshots for the on-device vision pipeline on
 *    Android API 26–29 (where `AccessibilityService.takeScreenshot()` does not exist).
 *
 * Security & lifecycle invariants:
 * - Zero disk persistence; frame buffers stay in memory only.
 * - Reuses an active projection session rather than re-prompting for consent.
 * - Releases `VirtualDisplay`, `ImageReader`, `MediaProjection`, and cached `Bitmap`
 *   cleanly on stop, revocation, or destroy.
 * - Rebuilds `VirtualDisplay` + `ImageReader` on orientation/resolution changes.
 * - Password managers / off-target Private-mode apps are redacted to solid black.
 */
class ScreenCaptureService : Service() {

    companion object {
        private const val TAG = "ScreenCaptureService"
        const val ACTION_START = "com.freefall.android.capture.START"
        const val ACTION_STOP = "com.freefall.android.capture.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private const val CHANNEL_ID = "freefall_capture"
        private const val NOTIFICATION_ID = 1001
        private const val MIN_FRAME_INTERVAL_MS = 450L

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var consentRevoked: Boolean = false
            private set

        private val latestFrameLock = Any()
        private var latestVisionBitmap: Bitmap? = null
        @Volatile
        private var latestVisionTimestampMs: Long = 0L

        /**
         * Returns a fresh mutable/immutable copy of the latest captured Bitmap for
         * on-device OCR/detection on API 26–29, or `null` if no session/frame is active.
         * Caller owns and must recycle the returned Bitmap.
         */
        fun acquireVisionBitmapCopy(maxAgeMs: Long = 5_000L): Bitmap? {
            if (!isRunning) return null
            synchronized(latestFrameLock) {
                val bmp = latestVisionBitmap ?: return null
                if (bmp.isRecycled) {
                    latestVisionBitmap = null
                    return null
                }
                if (System.currentTimeMillis() - latestVisionTimestampMs > maxAgeMs) {
                    return null
                }
                return runCatching {
                    bmp.copy(Bitmap.Config.ARGB_8888, false)
                }.getOrNull()
            }
        }

        private fun updateLatestVisionBitmap(bitmap: Bitmap) {
            synchronized(latestFrameLock) {
                val old = latestVisionBitmap
                latestVisionBitmap = bitmap
                latestVisionTimestampMs = System.currentTimeMillis()
                if (old != null && old !== bitmap && !old.isRecycled) {
                    runCatching { old.recycle() }
                }
            }
        }

        private fun clearLatestVisionBitmap() {
            synchronized(latestFrameLock) {
                val old = latestVisionBitmap
                latestVisionBitmap = null
                latestVisionTimestampMs = 0L
                if (old != null && !old.isRecycled) {
                    runCatching { old.recycle() }
                }
            }
        }

        fun startIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }

        fun stopIntent(context: Context): Intent =
            Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP
            }
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private var currentShotW: Int = 0
    private var currentShotH: Int = 0
    private var currentDisplayW: Int = 0
    private var currentDisplayH: Int = 0
    private var currentDensityDpi: Int = 0

    private val frameSeq = AtomicLong(1L)
    private var lastFrameSentMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCapture(revoked = false)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (isRunning && projection != null) {
                    Log.d(TAG, "Reusing existing active MediaProjection session")
                    return START_NOT_STICKY
                }
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val data = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
                if (resultCode != Activity.RESULT_OK || data == null) {
                    Log.w(TAG, "MediaProjection consent denied or missing result data")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat()
                startCapture(resultCode, data)
            }
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!isRunning || projection == null) return
        val dm = resources.displayMetrics
        if (dm.widthPixels != currentDisplayW || dm.heightPixels != currentDisplayH) {
            Log.i(TAG, "Display resized (${currentDisplayW}x${currentDisplayH} -> ${dm.widthPixels}x${dm.heightPixels}); rebuilding VirtualDisplay")
            rebuildVirtualDisplay()
        }
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.capture_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        )
        nm.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPending = PendingIntent.getService(
            this, 1,
            stopIntent(this),
            PendingIntent.FLAG_IMMUTABLE,
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_arq0n_mono)
            .setContentTitle(getString(R.string.capture_notification_title))
            .setContentText(getString(R.string.capture_notification_text))
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.action_stop), stopPending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        val runtime = (application as FreefallApplication).runtime
        consentRevoked = false

        val thread = HandlerThread("freefall-capture").also { it.start() }
        val handler = Handler(thread.looper)
        captureThread = thread
        captureHandler = handler

        val mpManager = getSystemService(MediaProjectionManager::class.java)
        val mp = runCatching { mpManager.getMediaProjection(resultCode, data) }.getOrNull() ?: run {
            Log.w(TAG, "getMediaProjection returned null")
            stopCapture(revoked = true)
            stopSelf()
            return
        }
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "MediaProjection session stopped/revoked by system or user")
                runtime.eventLog.add(
                    FeedKind.SYSTEM,
                    "Screen capture ended",
                    "MediaProjection permission stopped. Re-grant to resume visual capture on API 26–29.",
                )
                stopCapture(revoked = true)
                stopSelf()
            }
        }, handler)
        projection = mp

        if (!rebuildVirtualDisplay()) {
            stopCapture(revoked = false)
            stopSelf()
            return
        }

        isRunning = true
        runtime.setCaptureRunning(true)
        runtime.eventLog.add(
            FeedKind.SYSTEM,
            "Screen capture started",
            "${currentShotW}x${currentShotH} local MediaProjection ready",
        )
    }

    private fun rebuildVirtualDisplay(): Boolean {
        val mp = projection ?: return false
        val handler = captureHandler ?: return false
        val runtime = (application as FreefallApplication).runtime
        val settings = runtime.settingsStore.state.value
        val dm = resources.displayMetrics

        currentDisplayW = dm.widthPixels.coerceAtLeast(1)
        currentDisplayH = dm.heightPixels.coerceAtLeast(1)
        currentDensityDpi = dm.densityDpi

        val scale = (settings.maxFrameWidth.toDouble() / currentDisplayW.toDouble()).coerceAtMost(1.0)
        currentShotW = (currentDisplayW * scale).toInt().coerceAtLeast(320)
        currentShotH = (currentDisplayH * scale).toInt().coerceAtLeast(320)

        runtime.setLastFrameSize(currentShotW, currentShotH)

        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null

        val reader = ImageReader.newInstance(currentShotW, currentShotH, PixelFormat.RGBA_8888, 2)
        val shotW = currentShotW
        val shotH = currentShotH
        val dispW = currentDisplayW
        val dispH = currentDisplayH
        val density = dm.density.toDouble()

        reader.setOnImageAvailableListener({ r ->
            handleFrame(r, shotW, shotH, dispW, dispH, density)
        }, handler)
        imageReader = reader

        return runCatching {
            virtualDisplay = mp.createVirtualDisplay(
                "FreefallCapture",
                shotW,
                shotH,
                currentDensityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler,
            )
            true
        }.onFailure { err ->
            Log.e(TAG, "createVirtualDisplay failed: ${err.message}", err)
        }.getOrDefault(false)
    }

    private fun handleFrame(
        reader: ImageReader,
        shotW: Int,
        shotH: Int,
        displayW: Int,
        displayH: Int,
        density: Double,
    ) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        try {
            val now = System.currentTimeMillis()
            if (now - lastFrameSentMs < MIN_FRAME_INTERVAL_MS) return
            lastFrameSentMs = now

            val runtime = (application as FreefallApplication).runtime
            val settings = runtime.settingsStore.state.value
            val ax = FreefallAccessibilityService.instance
            val activePkg = ax?.lastActivePackage

            val redactFullFrame = (settings.hidePasswordManagers && SafetyGate.isPasswordManager(activePkg)) ||
                (settings.captureMode == "app" && activePkg != settings.targetPackage)

            val bitmap = if (redactFullFrame) {
                Bitmap.createBitmap(shotW, shotH, Bitmap.Config.ARGB_8888).also {
                    Canvas(it).drawColor(Color.BLACK)
                }
            } else {
                val plane = image.planes[0]
                val rowPadding = plane.rowStride - plane.pixelStride * shotW
                val paddedW = shotW + (if (plane.pixelStride > 0) rowPadding / plane.pixelStride else 0)
                val full = Bitmap.createBitmap(paddedW.coerceAtLeast(shotW), shotH, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(plane.buffer)
                if (paddedW == shotW) {
                    full
                } else {
                    Bitmap.createBitmap(full, 0, 0, shotW, shotH).also { full.recycle() }
                }
            }

            // Update local in-memory Bitmap cache for API 26–29 on-device vision pipeline.
            // (Redacted frames are NOT exposed to OCR/visual detection.)
            if (!redactFullFrame) {
                updateLatestVisionBitmap(bitmap)
            } else {
                clearLatestVisionBitmap()
            }

            if (!settings.offlineDemo) {
                val out = ByteArrayOutputStream(64 * 1024)
                bitmap.compress(Bitmap.CompressFormat.JPEG, 72, out)
                val jpegBytes = out.toByteArray()

                val seq = frameSeq.getAndIncrement()
                val ts = runtime.sessionClient.sessionClockSeconds()
                val meta = FrameMeta(
                    seq = seq.toInt(),
                    width = shotW,
                    height = shotH,
                    display = 0,
                    scale = density,
                    windows = if (redactFullFrame) 0 else 1,
                    captured = ts,
                )
                runtime.sessionClient.sendFrame(meta, jpegBytes, seq, ts)
                if (ax != null && !redactFullFrame) {
                    val mapper = FrameMapper(
                        shotWidth = shotW,
                        shotHeight = shotH,
                        displayWidthPx = displayW.toDouble(),
                        displayHeightPx = displayH.toDouble(),
                    )
                    val snap = ax.captureSnapshot(
                        mapper = mapper,
                        privateTargetPackage = if (settings.captureMode == "app") settings.targetPackage else null,
                    )
                    runtime.sessionClient.sendAxElements(seq.toInt(), shotW, shotH, snap.elements)
                }
            }

            // If we didn't retain this bitmap as latestVisionBitmap, recycle immediately.
            if (redactFullFrame && !bitmap.isRecycled) {
                bitmap.recycle()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Frame handling failed: ${t.message}")
        } finally {
            runCatching { image.close() }
        }
    }

    private fun stopCapture(revoked: Boolean) {
        isRunning = false
        consentRevoked = revoked
        clearLatestVisionBitmap()
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        runCatching { projection?.stop() }
        projection = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        (application as? FreefallApplication)?.runtime?.setCaptureRunning(false)
    }

    override fun onDestroy() {
        stopCapture(revoked = false)
        super.onDestroy()
    }
}
