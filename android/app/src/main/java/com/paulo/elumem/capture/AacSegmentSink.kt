package com.paulo.elumem.capture

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.ByteOrder

/**
 * One segment: PCM -> MediaCodec AAC-LC -> MediaMuxer .m4a (what the server sends on as `audio/mp4`).
 * A fresh encoder per segment, so every file is a complete stream on its own.
 */
internal class AacSegmentSink(
    private val file: File,
    private val sampleRate: Int,
    bitRate: Int = 48_000,
) : SegmentSink {
    private val codec: MediaCodec
    private val muxer: MediaMuxer
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var muxing = false
    private var frames = 0
    private var queued = 0L // samples given to the encoder
    private var released = false

    init {
        file.parentFile?.mkdirs()
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw e
        }
        muxer = try {
            MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } catch (e: Exception) {
            runCatching { codec.stop() }
            codec.release()
            throw e
        }
    }

    override fun write(pcm: ShortArray, offset: Int, length: Int) {
        var off = offset
        val end = offset + length
        var stuck = 0
        while (off < end) {
            val idx = codec.dequeueInputBuffer(TIMEOUT_US)
            if (idx < 0) {
                drain(untilEos = false)
                if (++stuck > MAX_WAITS) throw IOException("AAC encoder stalled")
                continue
            }
            stuck = 0
            val buf = codec.getInputBuffer(idx) ?: throw IOException("no encoder input buffer")
            buf.clear()
            val n = minOf(end - off, buf.remaining() / 2)
            buf.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, off, n)
            codec.queueInputBuffer(idx, 0, n * 2, ptsUs(), 0)
            queued += n
            off += n
            drain(untilEos = false)
        }
    }

    override fun close(): File? {
        var ok = false
        try {
            endOfStream()
            drain(untilEos = true)
            if (muxing && frames > 0) {
                muxer.stop()
                ok = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "segment ${file.name} failed", e)
        } finally {
            release()
            if (!ok) file.delete()
        }
        return if (ok) file else null
    }

    override fun abort() {
        release()
        file.delete()
    }

    private fun ptsUs() = queued * 1_000_000L / sampleRate

    private fun endOfStream() {
        var stuck = 0
        while (true) {
            val idx = codec.dequeueInputBuffer(TIMEOUT_US)
            if (idx >= 0) {
                codec.queueInputBuffer(idx, 0, 0, ptsUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                return
            }
            drain(untilEos = false)
            if (++stuck > MAX_WAITS) throw IOException("AAC encoder stalled at the end")
        }
    }

    private fun drain(untilEos: Boolean) {
        var waits = 0
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, if (untilEos) TIMEOUT_US else 0)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!untilEos || ++waits > MAX_WAITS) return
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> if (!muxing) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxing = true
                }
                idx >= 0 -> {
                    val out = codec.getOutputBuffer(idx)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!config && info.size > 0 && muxing && out != null) {
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        muxer.writeSampleData(track, out, info)
                        frames++
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private fun release() {
        if (released) return
        released = true
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { muxer.release() }
    }

    private companion object {
        const val TAG = "Elumem.Aac"
        const val TIMEOUT_US = 10_000L
        const val MAX_WAITS = 300 // ~3 s
    }
}
