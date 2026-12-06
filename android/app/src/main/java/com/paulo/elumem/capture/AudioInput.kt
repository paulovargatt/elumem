package com.paulo.elumem.capture

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log

/** Where PCM comes from (16-bit mono). The real one is [AudioRecordInput]; tests feed their own. */
internal interface AudioInput {
    val sampleRate: Int
    /** Starts (or restarts after [stop]) the capture; false if the microphone could not be taken. */
    fun start(): Boolean
    /** Blocking read of up to [buf].size samples: how many were read, 0 if none yet, < 0 on error. */
    fun read(buf: ShortArray): Int
    fun stop()
    fun release()
}

/** The microphone through [AudioRecord]: 16 kHz mono (44.1 kHz where 16 kHz is refused), a 4 s buffer. */
internal class AudioRecordInput private constructor(
    private val app: Context,
    private val record: AudioRecord,
    private val onSilenced: () -> Unit,
) : AudioInput {
    override val sampleRate: Int = record.sampleRate

    private val am = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    // another app (a call, voice typing...) took the mic: we keep getting silence, so say so
    private val watch = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            if (Build.VERSION.SDK_INT < 29) return
            val me = runCatching { record.audioSessionId }.getOrNull() ?: return
            if (configs.any { it.clientAudioSessionId == me && it.isClientSilenced }) onSilenced()
        }
    }
    private var watching = false

    override fun start(): Boolean {
        return try {
            record.startRecording()
            val ok = record.recordingState == AudioRecord.RECORDSTATE_RECORDING
            if (ok && !watching) {
                am?.registerAudioRecordingCallback(watch, main)
                watching = true
            }
            if (!ok) runCatching { record.stop() }
            ok
        } catch (e: Exception) {
            Log.w(TAG, "mic refused", e)
            false
        }
    }

    override fun read(buf: ShortArray): Int = record.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)

    override fun stop() {
        unwatch()
        runCatching { if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop() }
    }

    override fun release() {
        stop()
        runCatching { record.release() }
    }

    private fun unwatch() {
        if (watching) runCatching { am?.unregisterAudioRecordingCallback(watch) }
        watching = false
    }

    companion object {
        private const val TAG = "Elumem.Mic"
        private val RATES = intArrayOf(16_000, 44_100)

        /** The microphone, ready to [start]; null if no configuration works. Throws SecurityException without permission. */
        @SuppressLint("MissingPermission") // checked by Recorder.start; a SecurityException reaches the engine
        fun open(app: Context, onSilenced: () -> Unit): AudioRecordInput? {
            for (rate in RATES) {
                val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (min <= 0) continue
                val record = try {
                    AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.MIC)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setSampleRate(rate)
                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .build(),
                        )
                        // room for segment switches (encoder drain + new file) without dropping samples
                        .setBufferSizeInBytes(maxOf(min, rate * 2 * 4))
                        .build()
                } catch (e: SecurityException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "AudioRecord at $rate Hz failed", e)
                    continue
                }
                if (record.state == AudioRecord.STATE_INITIALIZED) return AudioRecordInput(app, record, onSilenced)
                record.release()
            }
            return null
        }
    }
}
