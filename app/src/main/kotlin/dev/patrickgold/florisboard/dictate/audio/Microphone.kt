/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 */

package dev.patrickgold.florisboard.dictate.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.Build

/** An open microphone: as much of an [AudioRecord] as [RecordingController] needs, so tests can do without one. */
internal interface Microphone {
    /** Starts listening. False when it cannot, because something else has the microphone. */
    fun start(): Boolean

    /** Waits for the next frames of 16 kHz mono PCM16. Zero or less means the microphone failed. */
    fun read(buffer: ByteArray): Int
    fun stop()
    fun release()

    /** The input device it listens to, as far as the platform says. */
    val deviceId: Int?

    /** Android hands out silence while another app has the microphone. Null when it does not tell. */
    val silencedByAnotherApp: Boolean?
}

/** Opens a microphone for a [android.media.MediaRecorder.AudioSource], or returns null when it is taken. */
internal interface Microphones {
    /** How much to read at a time. */
    val frameBytes: Int
    fun open(source: Int): Microphone?
}

internal object AndroidMicrophones : Microphones {
    private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
    private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT

    override val frameBytes: Int
        get() = AudioRecord.getMinBufferSize(RecordingController.SAMPLE_RATE, CHANNEL, ENCODING) * 2

    @SuppressLint("MissingPermission") // The caller holds RECORD_AUDIO; without it the state below says so.
    override fun open(source: Int): Microphone? {
        val record = AudioRecord(source, RecordingController.SAMPLE_RATE, CHANNEL, ENCODING, frameBytes)
        if (record.state == AudioRecord.STATE_INITIALIZED) return AndroidMicrophone(record)
        // It still holds the native record. Left to the garbage collector it makes the next attempt fail too.
        runCatching { record.release() }
        return null
    }

    private class AndroidMicrophone(private val record: AudioRecord) : Microphone {
        override fun start(): Boolean {
            record.startRecording()
            return record.recordingState == AudioRecord.RECORDSTATE_RECORDING
        }

        override fun read(buffer: ByteArray): Int = record.read(buffer, 0, buffer.size)
        override fun stop() = record.stop()
        override fun release() = record.release()
        override val deviceId: Int? get() = record.routedDevice?.id
        override val silencedByAnotherApp: Boolean?
            get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                record.activeRecordingConfiguration?.isClientSilenced
            } else null
    }
}
