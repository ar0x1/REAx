package com.arq0n.android.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import com.arq0n.android.Arq0nApplication
import com.arq0n.android.MainActivity
import com.arq0n.android.R
import com.arq0n.android.data.AgentVisualState

/**
 * Foreground microphone service listening for the spoken ARQ0N wake word (**"Aar Kon"**).
 *
 * Uses Android 14+ compliant `foregroundServiceType="microphone"` with a persistent silent
 * notification containing Pause/Resume and Stop controls. Automatically yields the microphone
 * while `VoiceAudioManager` is actively capturing a command or speaking so they never collide.
 *
 * NOTE: A future zero-beep offline KWS model (e.g. Sherpa-ONNX keyword spotter) can plug in
 * directly ahead of [handleTranscript] without changing overlay or command execution code.
 */
class WakeWordForegroundService : Service() {

    companion object {
        private const val TAG = "Arq0nWakeWord"
        private const val CHANNEL_ID = "arq0n_wake_word"
        private const val NOTIFICATION_ID = 4402
        const val ACTION_START = "com.arq0n.android.action.WAKE_START"
        const val ACTION_STOP = "com.arq0n.android.action.WAKE_STOP"
        const val ACTION_TOGGLE_PAUSE = "com.arq0n.android.action.WAKE_TOGGLE_PAUSE"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var isPaused: Boolean = false
            private set

        fun start(context: Context) {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return
            }
            val intent = Intent(context, WakeWordForegroundService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordForegroundService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var destroyed = false
    private var listeningNow = false
    private var lastTriggerMs = 0L

    private val restartRunnable = Runnable {
        if (!destroyed && !isPaused) {
            maybeStartListening()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        isPaused = false
        ensureChannel()
        startForegroundSafe()
        handler.postDelayed(restartRunnable, 500L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                isPaused = !isPaused
                if (isPaused) {
                    stopRecognizer()
                } else {
                    scheduleRestart(250L)
                }
                updateNotification()
            }
            else -> {
                isPaused = false
                scheduleRestart(300L)
                updateNotification()
            }
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ARQ0N Wake Word (\"Aar Kon\")",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Listens locally for \"Aar Kon\" to summon the floating chibi avatar."
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun startForegroundSafe() {
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WakeWordForegroundService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, WakeWordForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val status = if (isPaused) {
            "Wake word paused"
        } else {
            "Say \"Aar Kon\" to summon avatar"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_arq0n_mono)
            .setContentTitle("ARQ0N Companion")
            .setContentText(status)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, if (isPaused) "Resume" else "Pause", toggleIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun maybeStartListening() {
        if (destroyed || isPaused || listeningNow) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return
        }
        val runtime = (application as Arq0nApplication).runtime
        val state = runtime.agentState.value
        // Yield mic cleanly while assistant is actively listening/executing/processing
        if (state == AgentVisualState.LISTENING || state == AgentVisualState.PROCESSING) {
            scheduleRestart(1400L)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.w(TAG, "SpeechRecognizer unavailable on this device")
            scheduleRestart(5000L)
            return
        }

        stopRecognizer()
        val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(this) }.getOrNull() ?: run {
            scheduleRestart(3000L)
            return
        }
        recognizer = rec
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                listeningNow = true
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                listeningNow = false
            }

            override fun onError(error: Int) {
                listeningNow = false
                val backoff = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1800L
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        stopSelf()
                        return
                    }
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 550L
                    else -> 1500L
                }
                scheduleRestart(backoff)
            }

            override fun onResults(results: Bundle?) {
                listeningNow = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val triggered = matches.any { handleTranscript(it, isFinal = true) }
                scheduleRestart(if (triggered) 2600L else 500L)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                if (matches.any { handleTranscript(it, isFinal = false) }) {
                    stopRecognizer()
                    scheduleRestart(2800L)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 600L)
        }
        runCatching {
            listeningNow = true
            rec.startListening(intent)
        }.onFailure {
            listeningNow = false
            scheduleRestart(2500L)
        }
    }

    private fun handleTranscript(transcript: String, isFinal: Boolean): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastTriggerMs < 2400L) return false
        val match = WakeWordMatcher.match(transcript)
        if (!match.matched) return false

        // Wait for final result only if there's a partial trailing command still being spoken
        if (!isFinal && match.trailingCommand.isNotEmpty() && match.trailingCommand.length < 4) {
            return false
        }

        lastTriggerMs = now
        Log.d(TAG, "Wake word '${match.matchedPhrase}' detected (trailing='${match.trailingCommand}')")

        // 1. Summon floating chibi avatar peeking out from corner
        if (Settings.canDrawOverlays(this)) {
            if (OverlayCompanionService.instance == null) {
                OverlayCompanionService.start(this, summonNow = true)
            } else {
                OverlayCompanionService.instance?.summonFromCorner()
            }
        }

        val runtime = (application as Arq0nApplication).runtime
        if (match.trailingCommand.isNotBlank()) {
            // Single-breath wake + command ("Aar Kon YouTube khol")
            runtime.sendTextCommand(match.trailingCommand, spoken = true)
        } else {
            // Pure wake word ("Aar Kon") -> show listening state & capture command immediately
            runtime.setAgentState(AgentVisualState.LISTENING, "Listening...")
            runtime.voiceManager.startRecording()
        }
        return true
    }

    private fun stopRecognizer() {
        listeningNow = false
        recognizer?.let { rec ->
            runCatching { rec.stopListening() }
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
        recognizer = null
    }

    private fun scheduleRestart(delayMs: Long) {
        handler.removeCallbacks(restartRunnable)
        if (!destroyed && !isPaused) {
            handler.postDelayed(restartRunnable, delayMs)
        }
    }

    override fun onDestroy() {
        destroyed = true
        isRunning = false
        isPaused = false
        handler.removeCallbacksAndMessages(null)
        stopRecognizer()
        super.onDestroy()
    }
}
