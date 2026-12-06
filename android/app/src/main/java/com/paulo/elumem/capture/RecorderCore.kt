package com.paulo.elumem.capture

import java.io.File
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.sqrt

/** One segment file being written (AAC in .m4a for real, raw samples in tests). */
internal interface SegmentSink {
    fun write(pcm: ShortArray, offset: Int, length: Int)
    /** Ends the segment: the finished file, or null if nothing usable came out (the file is then gone). */
    fun close(): File?
    /** Drops the segment and its file. */
    fun abort()
}

internal fun interface SinkFactory {
    fun open(index: Int): SegmentSink
}

/**
 * The recorder's logic without Android: the state machine, gapless segmentation of the PCM stream,
 * elapsed time (counted in samples, so paused time never counts) and level metering. Not thread-safe:
 * the engine thread drives it.
 *
 * Every captured sample goes to exactly one segment: a segment is cut after exactly [segmentSamples]
 * samples, the rest of the same chunk starts the next one, which is opened lazily (no empty segment
 * at an exact boundary).
 */
internal class RecorderCore(
    val id: String,
    val sampleRate: Int,
    private val segmentSamples: Long,
    private val capSamples: Long,
    private val sinks: SinkFactory,
    /** A complete segment; [samples] = total samples handed so far, this one included. */
    private val onSegment: (index: Int, file: File, samples: Long) -> Unit,
    private val publish: (RecState) -> Unit,
    private val meter: LevelMeter = LevelMeter(),
) {
    init {
        require(sampleRate > 0 && segmentSamples > 0 && capSamples > 0)
    }

    var status = RecStatus.Idle
        private set

    /** Samples recorded (paused time excluded). */
    var samples = 0L
        private set

    /** Samples in segments already handed over. */
    var handedSamples = 0L
        private set

    /** Segments handed over; also the index of the next one. */
    var segments = 0
        private set

    private var sink: SegmentSink? = null
    private var inSegment = 0L

    val elapsedMs: Long get() = samples * 1000 / sampleRate
    val handedMs: Long get() = handedSamples * 1000 / sampleRate
    val capped: Boolean get() = samples >= capSamples

    fun start(): Boolean = move(RecStatus.Idle, RecStatus.Recording)

    fun pause(): Boolean = move(RecStatus.Recording, RecStatus.Paused) { meter.quiet() }

    fun resume(): Boolean = move(RecStatus.Paused, RecStatus.Recording)

    /**
     * Audio captured while recording. Ignored in any other state (nothing is written while paused).
     * Returns true once the cap is reached (samples past it are dropped).
     */
    fun feed(pcm: ShortArray, length: Int): Boolean {
        if (status != RecStatus.Recording || length <= 0) return capped
        var off = 0
        while (off < length && samples < capSamples) {
            val s = sink ?: sinks.open(segments).also { sink = it }
            val room = min(segmentSamples - inSegment, capSamples - samples)
            val take = min((length - off).toLong(), room).toInt()
            s.write(pcm, off, take)
            off += take
            inSegment += take
            samples += take
            if (inSegment == segmentSamples) closeSegment()
        }
        meter.push(LevelMeter.rms(pcm, 0, length))
        emit()
        return capped
    }

    /** Recording/Paused -> Finishing: the last partial segment is closed and handed over. False if not recording. */
    fun finish(): Boolean {
        if (status != RecStatus.Recording && status != RecStatus.Paused) return false
        status = RecStatus.Finishing
        meter.quiet()
        emit()
        if (sink != null) closeSegment()
        return true
    }

    /** Finishing -> Idle, once the voice note is handed over. */
    fun done(): Boolean = move(RecStatus.Finishing, RecStatus.Idle)

    /** Recording/Paused -> Idle, dropping the segment being written (handed ones are the caller's business). */
    fun discard(): Boolean {
        if (status != RecStatus.Recording && status != RecStatus.Paused) return false
        abortSegment()
        status = RecStatus.Idle
        meter.quiet()
        emit()
        return true
    }

    /** Drops the segment being written (encoder failure): the audio since the last cut is lost. */
    fun abortSegment() {
        runCatching { sink?.abort() }
        sink = null
        samples -= inSegment
        inSegment = 0
    }

    fun snapshot() = RecState(id, status, elapsedMs, meter.level, meter.history(), segments)

    private fun closeSegment() {
        val s = sink ?: return
        sink = null
        val n = inSegment
        inSegment = 0
        val file = s.close()
        if (file == null) {
            samples -= n // lost: not part of the note's duration either
            return
        }
        handedSamples += n
        onSegment(segments, file, handedSamples)
        segments++
    }

    private inline fun move(from: RecStatus, to: RecStatus, also: () -> Unit = {}): Boolean {
        if (status != from) return false
        status = to
        also()
        emit()
        return true
    }

    private fun emit() = publish(snapshot())
}

/**
 * RMS -> 0..1 on a dB scale ([floorDb] = 0, [ceilDb] = 1), smoothed with a fast attack and a slow
 * release (so the orb jumps with the voice and settles gently), plus a rolling history.
 */
internal class LevelMeter(
    private val floorDb: Double = -55.0,
    private val ceilDb: Double = -12.0,
    private val attack: Float = 0.55f,
    private val release: Float = 0.12f,
    private val size: Int = 64,
) {
    var level = 0f
        private set

    private val history = ArrayDeque<Float>(size)

    fun push(rms: Double): Float {
        val target = normalize(rms, floorDb, ceilDb)
        level += (target - level) * (if (target > level) attack else release)
        if (level < 0.001f) level = 0f
        level = level.coerceIn(0f, 1f)
        history.addLast(level)
        while (history.size > size) history.removeFirst()
        return level
    }

    /** Paused or done: the level drops at once (the history stays, frozen). */
    fun quiet() { level = 0f }

    fun history(): List<Float> = history.toList()

    companion object {
        /** RMS of 16-bit samples, 0..1 of full scale. */
        fun rms(pcm: ShortArray, offset: Int, length: Int): Double {
            if (length <= 0) return 0.0
            var sum = 0.0
            for (i in offset until offset + length) {
                val v = pcm[i] / 32768.0
                sum += v * v
            }
            return sqrt(sum / length)
        }

        fun normalize(rms: Double, floorDb: Double = -55.0, ceilDb: Double = -12.0): Float {
            if (rms <= 0.0) return 0f
            val db = 20 * log10(rms)
            return ((db - floorDb) / (ceilDb - floorDb)).coerceIn(0.0, 1.0).toFloat()
        }
    }
}
