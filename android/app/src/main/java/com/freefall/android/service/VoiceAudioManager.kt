package com.freefall.android.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.freefall.android.data.AgentVisualState
import com.freefall.android.data.FeedKind
import com.freefall.android.data.FreefallRuntime
import com.freefall.android.protocol.MediaFrameCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Handles ARQ0N offline voice input (Android `SpeechRecognizer`, tap-to-talk with live partial text)
 * and offline voice output (Android `TextToSpeech` with `USAGE_ASSISTANT` and locale fallback).
 */
class VoiceAudioManager(
    private val context: Context,
    private val runtime: FreefallRuntime,
) {
    private var recordJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady: Boolean = false
    @Volatile
    private var ttsInitializing: Boolean = false
    @Volatile
    private var pendingSpeakText: String? = null
    @Volatile
    private var listeningActive: Boolean = false
    private val audioSeq = AtomicLong(1L)

    init {
        // Warm up TTS engine early so the first spoken reply plays immediately
        initTts()
    }

    private fun initTts() {
        if (tts != null || ttsInitializing) return
        ttsInitializing = true
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                ttsInitializing = false
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts
                    if (engine != null) {
                        engine.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        val localeResult = engine.setLanguage(Locale.getDefault())
                        if (localeResult == TextToSpeech.LANG_MISSING_DATA ||
                            localeResult == TextToSpeech.LANG_NOT_SUPPORTED
                        ) {
                            val enResult = engine.setLanguage(Locale.ENGLISH)
                            if (enResult == TextToSpeech.LANG_MISSING_DATA ||
                                enResult == TextToSpeech.LANG_NOT_SUPPORTED
                            ) {
                                engine.setLanguage(Locale.US)
                            }
                        }
                        ttsReady = true
                        val queued = pendingSpeakText
                        pendingSpeakText = null
                        if (!queued.isNullOrBlank() && runtime.settingsStore.state.value.speakReplies) {
                            engine.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "arq0n-say")
                        }
                    }
                } else {
                    ttsReady = false
                    pendingSpeakText = null
                    runtime.eventLog.add(
                        FeedKind.ERROR,
                        "Voice output unavailable",
                        "Check Phone Settings → Text-to-speech engine.",
                    )
                }
            }
        }.onFailure { err ->
            ttsInitializing = false
            ttsReady = false
            runtime.eventLog.add(
                FeedKind.ERROR,
                "Voice output failed",
                err.message ?: "Could not start TextToSpeech",
            )
        }
    }

    fun toggleRecording() {
        if (runtime.recordingVoice.value || listeningActive) {
            stopRecording()
        } else {
            startRecording()
        }
    }

    @SuppressLint("MissingPermission")
    fun startRecording() {
        if (runtime.recordingVoice.value || listeningActive) return
        val settings = runtime.settingsStore.state.value
        if (settings.offlineDemo) {
            startSpeechRecognizer()
            return
        }

        val minBuf = AudioRecord.getMinBufferSize(
            MediaFrameCodec.AUDIO_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) {
            runtime.eventLog.add(FeedKind.ERROR, "Microphone unavailable", "Invalid PCM buffer size")
            return
        }

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaFrameCodec.AUDIO_SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
        }.getOrNull()

        if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder?.release()
            runtime.eventLog.add(FeedKind.ERROR, "Microphone permission required", "Grant Microphone in Setup.")
            return
        }

        audioRecord = recorder
        recorder.startRecording()
        runtime.setRecordingVoice(true)
        runtime.setStatusLabel("Listening…")

        recordJob = runtime.scope.launch(Dispatchers.IO) {
            val chunk = ByteArray(2400) // ~50ms @ 24kHz PCM16 mono
            while (isActive && runtime.recordingVoice.value) {
                val read = recorder.read(chunk, 0, chunk.size)
                if (read > 0) {
                    val payload = if (read == chunk.size) chunk.copyOf() else chunk.copyOf(read)
                    runtime.sessionClient.sendAudioChunk(
                        payload = payload,
                        seq = audioSeq.getAndIncrement(),
                        ts = runtime.sessionClient.sessionClockSeconds(),
                    )
                }
            }
        }
    }

    fun stopRecording(emitEnd: Boolean = true) {
        if (!runtime.recordingVoice.value && !listeningActive && audioRecord == null) return
        listeningActive = false
        runtime.setRecordingVoice(false)
        recordJob?.cancel()
        recordJob = null
        audioRecord?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        audioRecord = null
        runtime.scope.launch(Dispatchers.Main) {
            speechRecognizer?.let {
                runCatching { it.stopListening() }
            }
        }
        if (emitEnd && !runtime.settingsStore.state.value.offlineDemo) {
            runtime.sessionClient.sendAudioEnd()
        }
        if (!emitEnd) {
            runtime.setAgentState(AgentVisualState.IDLE, "Ready")
            runtime.setStatusLabel("Ready")
        }
    }

    fun startSpeechRecognizer() {
        runtime.scope.launch(Dispatchers.Main) {
            val hasStandard = SpeechRecognizer.isRecognitionAvailable(context)
            val hasOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

            if (!hasStandard && !hasOnDevice) {
                runtime.setRecordingVoice(false)
                runtime.setAgentState(AgentVisualState.FAILED, "Voice service unavailable")
                runtime.eventLog.add(
                    FeedKind.ERROR,
                    "Speech service not found",
                    "Install/enable Google Speech Services or type below.",
                )
                return@launch
            }

            // Always recreate cleanly if previous recognizer hit an error or was null
            val recognizer = speechRecognizer ?: runCatching {
                if (hasOnDevice) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
            }.getOrElse {
                runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
            }?.also { created ->
                speechRecognizer = created
                created.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        listeningActive = true
                        runtime.setRecordingVoice(true)
                        runtime.setAgentState(AgentVisualState.LISTENING, "Speak now…")
                        runtime.setStatusLabel("Listening…")
                    }

                    override fun onBeginningOfSpeech() {
                        listeningActive = true
                        runtime.setAgentState(AgentVisualState.LISTENING, "Listening…")
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                        if (!partial.isNullOrBlank()) {
                            runtime.setAgentState(AgentVisualState.LISTENING, partial)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        listeningActive = false
                        runtime.setRecordingVoice(false)
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!text.isNullOrBlank()) {
                            runtime.sendTextCommand(text, spoken = true)
                        } else {
                            runtime.setAgentState(AgentVisualState.IDLE, "Didn't catch that")
                            runtime.setStatusLabel("Ready")
                        }
                    }

                    override fun onError(error: Int) {
                        listeningActive = false
                        runtime.setRecordingVoice(false)
                        val msg = speechErrorMessage(error)
                        if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            runtime.setAgentState(AgentVisualState.IDLE, msg)
                        } else {
                            runtime.setAgentState(AgentVisualState.FAILED, msg)
                            runtime.eventLog.add(FeedKind.ERROR, "Voice input error", msg)
                        }
                        runtime.setStatusLabel("Ready")
                        // Reset recognizer instance after hard errors so the next tap starts fresh
                        if (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                            runCatching { speechRecognizer?.destroy() }
                            speechRecognizer = null
                        }
                    }

                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        listeningActive = false
                        runtime.setRecordingVoice(false)
                        runtime.setAgentState(AgentVisualState.PROCESSING, "Finishing…")
                    }
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }

            if (recognizer == null) {
                runtime.setAgentState(AgentVisualState.FAILED, "Could not start mic")
                runtime.eventLog.add(FeedKind.ERROR, "Could not start SpeechRecognizer", "Check app permissions.")
                return@launch
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }

            listeningActive = true
            runtime.setRecordingVoice(true)
            runtime.setAgentState(AgentVisualState.LISTENING, "Listening…")
            runCatching {
                recognizer.startListening(intent)
            }.onFailure { err ->
                listeningActive = false
                runtime.setRecordingVoice(false)
                runtime.setAgentState(AgentVisualState.FAILED, "Mic failed")
                runtime.eventLog.add(FeedKind.ERROR, "Voice start failed", err.message ?: "Unknown error")
            }
        }
    }

    private fun speechErrorMessage(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
        SpeechRecognizer.ERROR_CLIENT -> "Voice client busy — tap again"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow Microphone in Setup"
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Offline voice pack needed"
        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic busy — try again"
        SpeechRecognizer.ERROR_SERVER -> "Speech service error"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard"
        12 /* ERROR_LANGUAGE_NOT_SUPPORTED */ -> "Language not installed offline"
        13 /* ERROR_LANGUAGE_UNAVAILABLE */ -> "Download offline voice pack in Settings"
        else -> "Voice error ($code)"
    }

    fun speakOffline(text: String) {
        if (!runtime.settingsStore.state.value.speakReplies || text.isBlank()) return
        runtime.scope.launch(Dispatchers.Main) {
            if (tts == null) {
                pendingSpeakText = text
                initTts()
                return@launch
            }
            if (!ttsReady) {
                pendingSpeakText = text
                return@launch
            }
            val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "arq0n-say")
            if (result == TextToSpeech.ERROR) {
                runtime.eventLog.add(
                    FeedKind.ERROR,
                    "Could not speak reply",
                    "Check Phone Settings → Text-to-speech.",
                )
            }
        }
    }

    fun playVoiceOutChunk(pcm16LeBytes: ByteArray) {
        if (!runtime.settingsStore.state.value.speakReplies) return
        val track = audioTrack ?: run {
            val minBuf = AudioTrack.getMinBufferSize(
                MediaFrameCodec.AUDIO_SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(MediaFrameCodec.AUDIO_SAMPLE_RATE_HZ)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .build()
                .also {
                    it.play()
                    audioTrack = it
                }
        }
        track.write(pcm16LeBytes, 0, pcm16LeBytes.size)
    }

    fun release() {
        stopRecording(emitEnd = false)
        audioTrack?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        audioTrack = null
        speechRecognizer?.let { runCatching { it.destroy() } }
        speechRecognizer = null
        tts?.let {
            runCatching { it.stop() }
            runCatching { it.shutdown() }
        }
        tts = null
        ttsReady = false
        ttsInitializing = false
        pendingSpeakText = null
    }
}
