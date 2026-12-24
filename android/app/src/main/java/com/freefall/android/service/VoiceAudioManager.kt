package com.freefall.android.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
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
 * Handles Freefall audio streams:
 * - Offline mode (default): Android on-device `SpeechRecognizer` (`EXTRA_PREFER_OFFLINE=true`)
 *   + built-in offline `TextToSpeech` for opt-in spoken replies.
 * - Remote brain mode: PCM16 24 kHz mono (`kind=2` input, `kind=3` voice_out playback).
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
    private val audioSeq = AtomicLong(1L)

    @SuppressLint("MissingPermission")
    fun startRecording() {
        if (runtime.recordingVoice.value) return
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
            runtime.eventLog.add(FeedKind.ERROR, "Microphone permission required", "Grant RECORD_AUDIO in Setup.")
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
        if (!runtime.recordingVoice.value && audioRecord == null && speechRecognizer == null) return
        runtime.setRecordingVoice(false)
        recordJob?.cancel()
        recordJob = null
        audioRecord?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        audioRecord = null
        speechRecognizer?.let {
            runCatching { it.stopListening() }
        }
        if (emitEnd && !runtime.settingsStore.state.value.offlineDemo) {
            runtime.sessionClient.sendAudioEnd()
        }
        runtime.setStatusLabel("Thinking…")
    }

    fun startSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            runtime.eventLog.add(FeedKind.SYSTEM, "On-device speech unavailable", "Use the text command box below.")
            return
        }
        runtime.scope.launch(Dispatchers.Main) {
            val recognizer = speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
                speechRecognizer = it
                it.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        runtime.setRecordingVoice(true)
                        runtime.setStatusLabel("Listening…")
                    }

                    override fun onResults(results: Bundle?) {
                        runtime.setRecordingVoice(false)
                        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!text.isNullOrBlank()) {
                            runtime.sendTextCommand(text, spoken = true)
                        } else {
                            runtime.setStatusLabel("Ready")
                        }
                    }

                    override fun onError(error: Int) {
                        runtime.setRecordingVoice(false)
                        runtime.setStatusLabel("Ready")
                    }

                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        runtime.setRecordingVoice(false)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            recognizer.startListening(intent)
        }
    }

    fun speakOffline(text: String) {
        if (!runtime.settingsStore.state.value.speakReplies || text.isBlank()) return
        if (tts == null) {
            tts = TextToSpeech(context) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (ttsReady) {
                    tts?.language = Locale.getDefault()
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "freefall-say")
                }
            }
            return
        }
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "freefall-say")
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
    }
}
