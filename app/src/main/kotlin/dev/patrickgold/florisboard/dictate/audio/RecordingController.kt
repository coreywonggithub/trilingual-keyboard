/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.SystemClock
import dev.patrickgold.florisboard.diagnostics.FlightLog
import kotlinx.coroutines.delay
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** How a microphone stopped delivering sound while recording. */
enum class MicLoss {
    /** Reading from it only gives errors. */
    FAILING,

    /** It delivers frames, all of them exact zeros. */
    SILENT,
}

/**
 * Records microphone audio into a 16 kHz mono PCM16 **WAV** file in the app cache.
 *
 * WAV is used (rather than the previous AAC/m4a) because it is universally accepted by every
 * transcription path — including the multimodal `chat/completions` `input_audio` endpoint (issue #130),
 * which only takes wav/mp3 — and 16 kHz mono is exactly what speech models consume, so there is no
 * quality loss and the payload stays small (~1.9 MB/min). Captured via a [Microphone]; raw PCM is streamed
 * to the file behind a placeholder header that is patched with the real sizes on [stop], so long
 * recordings never have to be held in memory.
 *
 * Requires the RECORD_AUDIO runtime permission; [start] throws if the microphone cannot be acquired.
 */
class RecordingController internal constructor(
    private val cacheDir: File,
    private val microphones: Microphones,
    private val now: () -> Long,
) {
    constructor(context: Context) : this(context.cacheDir, AndroidMicrophones, SystemClock::elapsedRealtime)

    /** What the capture thread listens to; null while [swapSource] is changing it. */
    @Volatile private var mic: Microphone? = null
    private var activeSource = MediaRecorder.AudioSource.MIC
    // Guards handing [mic] over between a swap that puts one in and a stop that takes it away.
    private val micLock = Any()
    /** The longest stretch of nothing but zeros, for the [FlightLog]. */
    @Volatile private var longestSilentMs = 0L
    private var thread: Thread? = null
    private var raf: RandomAccessFile? = null
    // Serializes access to [raf]/[pcmBytes] between the capture thread's per-frame write and a caller's
    // [rotate]/[stop], so a mid-recording segment cut can never race with a frame write.
    private val fileLock = Any()
    private var segmentSeq = 0
    @Volatile private var recording = false
    @Volatile private var paused = false
    @Volatile private var pcmBytes = 0L
    /** Peak |sample| (0..32767) seen since the last [maxAmplitude] call; drives the waveform. */
    @Volatile private var peak = 0

    /** The file the current/last recording was written to, or null if nothing was recorded yet. */
    var outputFile: File? = null
        private set

    val isRecording: Boolean
        get() = recording

    /**
     * Starts a new recording. A microphone that is busy for a moment is waited for (see [acquire]); this throws only
     * when it stays unavailable (or the permission is missing), and then nothing is left open.
     *
     * [audioSource] defaults to the local mic; pass [MediaRecorder.AudioSource.VOICE_COMMUNICATION]
     * when recording is routed through a Bluetooth SCO headset.
     *
     * [pcmSink], if given, receives every captured mono 16-bit LE PCM frame as it arrives — used to stream
     * audio to a realtime transcription session (issue #128) while the WAV is still written in parallel
     * (so the batch path / fallback / resend flows are intact). The buffer is reused after the callback
     * returns, so consumers must synchronously copy/encode/queue the first [len] bytes if they need to keep
     * them. Called on the capture thread; keep it non-blocking (hand the bytes to a queue/socket and return).
     *
     * [onMicLost] is called on the capture thread when the microphone has stopped delivering sound, and again as
     * long as that lasts. The owner then swaps it ([swapSource]) or ends the dictation.
     */
    suspend fun start(
        audioSource: Int = MediaRecorder.AudioSource.MIC,
        pcmSink: ((pcm16: ByteArray, len: Int) -> Unit)? = null,
        onMicLost: ((MicLoss) -> Unit)? = null,
    ) {
        if (recording) return
        val opened = acquire(audioSource) ?: error("AudioRecord failed to initialize")
        val file = File(cacheDir, AUDIO_FILE_NAME)
        val out = try {
            RandomAccessFile(file, "rw").apply {
                setLength(0)
                write(ByteArray(WAV_HEADER_SIZE)) // placeholder; patched in stop()
            }
        } catch (t: Throwable) {
            close(opened)
            throw t
        }
        mic = opened
        activeSource = audioSource
        raf = out
        outputFile = file
        pcmBytes = 0
        peak = 0
        longestSilentMs = 0
        paused = false
        recording = true
        thread = Thread { capture(pcmSink, onMicLost) }.also { it.start() }
    }

    /** Runs on its own thread for the length of the recording, across every [swapSource]. */
    private fun capture(pcmSink: ((ByteArray, Int) -> Unit)?, onMicLost: ((MicLoss) -> Unit)?) {
        val buf = ByteArray(microphones.frameBytes)
        fun report(loss: MicLoss) {
            if (recording) runCatching { onMicLost?.invoke(loss) }
        }
        var failingSince: Long? = null
        var silentSince: Long? = null
        var silenceReportedAt = 0L
        while (recording) {
            val current = mic
            if (current == null) {
                // Being swapped. Waiting here keeps the file, the level and the stream across the change.
                Thread.sleep(SWAP_PARK_MS)
                failingSince = null
                continue
            }
            val n = runCatching { current.read(buf) }.getOrDefault(-1)
            if (n <= 0) {
                if (mic !== current) continue // taken down by a swap or a stop
                // A lost microphone does not wait, it fails at once and forever, which used to spin at full speed
                // while nothing was recorded. How long that lasts tells a loss from a hiccup, not how often.
                val at = now()
                val since = failingSince ?: at.also { failingSince = it }
                Thread.sleep(READ_ERROR_PAUSE_MS)
                if (at - since >= READ_ERROR_MS) {
                    failingSince = null
                    report(MicLoss.FAILING)
                }
                continue
            }
            failingSince = null
            // Keep reading while paused (so the mic buffer never overflows) but drop the samples.
            if (paused) {
                silentSince = null
                continue
            }
            // Write under the lock so a concurrent rotate() sees a consistent raf/pcmBytes and the
            // frame lands in the correct segment file (never split across a rotation).
            synchronized(fileLock) {
                runCatching { raf?.write(buf, 0, n) }
                pcmBytes += n
            }
            val framePeak = peakOf(buf, n)
            if (framePeak > peak) peak = framePeak
            if (pcmSink != null) runCatching { pcmSink(buf, n) }
            // A headset that went away keeps delivering exact zeros, and so does Android while another app has the
            // microphone. A microphone that listens nearly always has some noise of its own.
            if (framePeak > 0) {
                silentSince = null
                continue
            }
            val at = now()
            val since = silentSince ?: at.also { silentSince = it; silenceReportedAt = it }
            longestSilentMs = maxOf(longestSilentMs, at - since)
            if (at - silenceReportedAt >= DEAD_SILENCE_MS) {
                silenceReportedAt = at
                report(MicLoss.SILENT)
            }
        }
    }

    /**
     * Opens the microphone and starts it, trying for about half a second. Android hands it over instead of sharing
     * it, so just after a call or another app has let go it is not free yet.
     */
    private suspend fun acquire(source: Int): Microphone? {
        repeat(ACQUIRE_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(ACQUIRE_RETRY_MS)
            val opened = runCatching { microphones.open(source) }.getOrNull() ?: return@repeat
            if (runCatching { opened.start() }.getOrDefault(false)) return opened
            close(opened)
        }
        return null
    }

    private fun close(microphone: Microphone?) {
        runCatching { microphone?.stop() }
        runCatching { microphone?.release() }
    }

    /**
     * Puts another microphone under the running recording. Every source is read as 16 kHz mono, so the same file and
     * the same live stream simply go on; only the moment in between is missing. When [newSource] cannot be had, the
     * source used so far is tried once more. False when there is no microphone at all: what was recorded until
     * then is safe, and the owner should end the dictation. From the original project (c82c8197, their #411).
     */
    suspend fun swapSource(newSource: Int): Boolean {
        if (!recording) return false
        val previous = activeSource
        close(synchronized(micLock) { mic.also { mic = null } })
        var source = newSource
        var opened = acquire(newSource)
        if (opened == null && newSource != previous) {
            source = previous
            opened = acquire(previous)
        }
        if (opened == null) return false
        val installed = synchronized(micLock) {
            // A stop in the meantime wins, or this microphone would stay open after the dictation.
            if (recording) {
                activeSource = source
                mic = opened
            }
            recording
        }
        if (!installed) close(opened)
        return installed
    }

    /** The input device this recording listens to, or null if the platform has not said. */
    fun inputDeviceId(): Int? = runCatching { mic?.deviceId }.getOrNull()

    /** Whether another app has the microphone right now, so that Android gives this one silence. */
    fun silencedByAnotherApp(): Boolean? = runCatching { mic?.silencedByAnotherApp }.getOrNull()

    /**
     * Cuts the current segment WITHOUT stopping the microphone (long-form segmented dictation, issue
     * #170): finalizes the in-progress WAV, hands it back for background transcription, and immediately
     * reopens a fresh WAV so recording continues seamlessly. Returns the finalized segment file, or null
     * if nothing usable was captured since the last cut. Safe to call off the main thread while recording.
     */
    fun rotate(): File? = synchronized(fileLock) {
        if (!recording) return@synchronized null
        val old = raf ?: return@synchronized null
        val bytes = pcmBytes
        val base = outputFile
        val segment = try {
            old.seek(0)
            old.write(wavHeader(bytes))
            old.close()
            if (bytes > 0 && base != null) {
                val seg = File(cacheDir, "dictate_seg_${segmentSeq++}.wav")
                seg.delete()
                if (base.renameTo(seg)) seg else null
            } else null
        } catch (_: Throwable) {
            null
        }
        // Reopen a fresh WAV (the base name is now free after the rename) for the continuing recording.
        val file = File(cacheDir, AUDIO_FILE_NAME)
        raf = try {
            RandomAccessFile(file, "rw").apply {
                setLength(0)
                write(ByteArray(WAV_HEADER_SIZE))
            }
        } catch (_: Throwable) {
            null
        }
        outputFile = file
        pcmBytes = 0
        segment
    }

    /**
     * Stops the recording and returns the finished WAV file, or null if nothing usable was captured. The
     * recorder is always released.
     */
    fun stop(): File? {
        if (!recording) return null
        recording = false
        FlightLog.note("recorded", "bytes" to pcmBytes, "silentMs" to longestSilentMs, "source" to activeSource)
        // AudioRecord.read(byte[], …) is blocking. Stop the native recorder first so a read waiting for
        // microphone frames returns before we join the capture thread. On the normal path, release only
        // after the reader exits; if stop fails, release early so the microphone still cannot leak.
        // [recording] is false already, so a swap under way either finds its microphone taken here or closes it.
        val rec = synchronized(micLock) { mic.also { mic = null } }
        val stopped = rec != null && runCatching { rec.stop() }.isSuccess
        if (!stopped) runCatching { rec?.release() }
        runCatching { thread?.join() }
        thread = null
        if (stopped) runCatching { rec?.release() }
        return synchronized(fileLock) {
            val out = raf ?: return@synchronized null
            raf = null
            val bytes = pcmBytes
            val file = outputFile
            try {
                out.seek(0)
                out.write(wavHeader(bytes))
                out.close()
                if (bytes > 0) file else { file?.delete(); null }
            } catch (_: Throwable) {
                runCatching { out.close() }
                file?.delete()
                null
            }
        }
    }

    /** The peak microphone amplitude (0..32767) since the previous call, or 0 when not recording. */
    fun maxAmplitude(): Int {
        val p = peak
        peak = 0
        return p
    }

    /** Pauses the in-progress recording (samples are dropped until [resume]). No-op if not recording. */
    fun pause() {
        paused = true
    }

    /** Resumes a previously paused recording. No-op if not recording. */
    fun resume() {
        paused = false
    }

    /** Stops and discards the current recording without returning it. */
    fun cancel() {
        stop()
        outputFile?.delete()
    }

    /** The loudest sample of this one frame. Zero only when every sample is. */
    private fun peakOf(buf: ByteArray, length: Int): Int {
        var max = 0
        var i = 0
        while (i + 1 < length) {
            val sample = (buf[i].toInt() and 0xff) or (buf[i + 1].toInt() shl 8) // little-endian PCM16
            val abs = if (sample < 0) -sample else sample
            if (abs > max) max = abs
            i += 2
        }
        return max.coerceAtMost(32767)
    }

    private fun wavHeader(dataLen: Long): ByteArray {
        val byteRate = SAMPLE_RATE * CHANNELS * BITS_PER_SAMPLE / 8
        return ByteBuffer.allocate(WAV_HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt((36 + dataLen).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)                                  // PCM subchunk size
            putShort(1)                                 // audio format = PCM
            putShort(CHANNELS.toShort())
            putInt(SAMPLE_RATE)
            putInt(byteRate)
            putShort((CHANNELS * BITS_PER_SAMPLE / 8).toShort()) // block align
            putShort(BITS_PER_SAMPLE.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataLen.toInt())
        }.array()
    }

    companion object {
        private const val AUDIO_FILE_NAME = "dictate_audio.wav"
        internal const val SAMPLE_RATE = 16_000
        private const val CHANNELS = 1
        private const val BITS_PER_SAMPLE = 16
        private const val WAV_HEADER_SIZE = 44
        private const val ACQUIRE_ATTEMPTS = 5
        private const val ACQUIRE_RETRY_MS = 120L
        private const val SWAP_PARK_MS = 5L
        private const val READ_ERROR_PAUSE_MS = 20L
        private const val READ_ERROR_MS = 400L
        private const val DEAD_SILENCE_MS = 1_500L
    }
}
