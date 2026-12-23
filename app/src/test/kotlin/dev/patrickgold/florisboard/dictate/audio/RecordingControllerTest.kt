/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 */

package dev.patrickgold.florisboard.dictate.audio

import io.kotest.assertions.nondeterministic.eventually
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeInRange
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.createTempDirectory
import kotlin.time.Duration.Companion.seconds

private const val FRAME_BYTES = 320 // 10 ms

/** A microphone that hears [level], until told to fail. Each frame takes about a millisecond. */
private class FakeMicrophone(val source: Int, @Volatile var level: Int, private val starts: Boolean = true) : Microphone {
    @Volatile var failing = false
    @Volatile var stopped = false
    @Volatile var released = false

    override fun start() = starts
    override fun read(buffer: ByteArray): Int {
        if (failing || stopped || released) return -3
        Thread.sleep(1)
        for (i in buffer.indices step 2) {
            buffer[i] = level.toByte()
            buffer[i + 1] = (level shr 8).toByte()
        }
        return buffer.size
    }
    override fun stop() { stopped = true }
    override fun release() { released = true }
    override val deviceId: Int? = source
    override val silencedByAnotherApp: Boolean? = false
}

/** [next] decides what an attempt to open gives; null is a microphone someone else has. */
private class FakeMicrophones(val next: (attempt: Int, source: Int) -> FakeMicrophone?) : Microphones {
    val opened = CopyOnWriteArrayList<FakeMicrophone>()
    @Volatile var attempts = 0
    override val frameBytes = FRAME_BYTES
    override fun open(source: Int): Microphone? = next(++attempts, source)?.also { opened += it }
}

private fun samplesOf(wav: File): List<Int> {
    val bytes = wav.readBytes()
    val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    header.getInt(40) shouldBe bytes.size - 44
    header.getInt(24) shouldBe 16_000
    val pcm = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    return List(pcm.remaining()) { pcm.get().toInt() }
}

class RecordingControllerTest : FunSpec({
    val dir = createTempDirectory("recording").toFile()
    afterSpec { dir.deleteRecursively() }
    val clock = { System.nanoTime() / 1_000_000 }
    fun recorder(microphones: Microphones) = RecordingController(dir, microphones, clock)

    test("a microphone that is busy at first is waited for") {
        val microphones = FakeMicrophones { attempt, source ->
            when (attempt) {
                1 -> null
                2 -> FakeMicrophone(source, 500, starts = false)
                else -> FakeMicrophone(source, 500)
            }
        }
        val recorder = recorder(microphones)
        recorder.start(1)
        delay(50)
        samplesOf(recorder.stop()!!).distinct() shouldBe listOf(500)
        microphones.attempts shouldBe 3
        microphones.opened.all { it.released } shouldBe true
    }

    test("a microphone that stays busy fails the start and leaves nothing open") {
        val microphones = FakeMicrophones { _, source -> FakeMicrophone(source, 1, starts = false) }
        val recorder = recorder(microphones)
        shouldThrow<IllegalStateException> { recorder.start(1) }
        recorder.isRecording shouldBe false
        recorder.stop() shouldBe null
        microphones.opened.size shouldBe 5
        microphones.opened.all { it.released } shouldBe true
    }

    test("a microphone lost halfway is replaced and the dictation is one recording") {
        val microphones = FakeMicrophones { attempt, source -> FakeMicrophone(source, if (attempt == 1) 700 else 900) }
        val losses = CopyOnWriteArrayList<MicLoss>()
        val streamed = CopyOnWriteArrayList<Int>()
        val recorder = recorder(microphones)
        recorder.start(7, pcmSink = { pcm, _ -> streamed += (pcm[0].toInt() and 0xff) or (pcm[1].toInt() shl 8) }) { losses += it }
        delay(60)
        val lostAt = clock()
        microphones.opened[0].failing = true
        eventually(3.seconds) { losses shouldContain MicLoss.FAILING }
        (clock() - lostAt) shouldBeInRange 350L..1_500L // neither at the first hiccup nor much later
        recorder.swapSource(1) shouldBe true
        delay(60)
        val samples = samplesOf(recorder.stop()!!)
        samples.distinct() shouldBe listOf(700, 900) // what was said before, then after, nothing in between
        samples.count { it == 700 } shouldBeGreaterThan 1_000
        samples.count { it == 900 } shouldBeGreaterThan 1_000
        streamed.distinct() shouldBe listOf(700, 900)
        microphones.opened.map { it.source } shouldBe listOf(7, 1)
        microphones.opened.all { it.released } shouldBe true
    }

    test("a hiccup is no loss") {
        val microphones = FakeMicrophones { _, source -> FakeMicrophone(source, 700) }
        val losses = CopyOnWriteArrayList<MicLoss>()
        val recorder = recorder(microphones)
        recorder.start(1) { losses += it }
        repeat(4) {
            microphones.opened[0].failing = true
            delay(150)
            microphones.opened[0].failing = false
            delay(50)
        }
        recorder.stop() shouldNotBe null
        losses.toList() shouldBe emptyList()
    }

    test("only exact silence counts as silence, and a pause does not") {
        val microphones = FakeMicrophones { _, source -> FakeMicrophone(source, 1) }
        val losses = CopyOnWriteArrayList<MicLoss>()
        val recorder = recorder(microphones)
        recorder.start(1) { losses += it }
        delay(1_800)
        losses.toList() shouldBe emptyList() // a very quiet room
        microphones.opened[0].level = 0
        recorder.pause()
        delay(1_800)
        losses.toList() shouldBe emptyList()
        recorder.resume()
        eventually(3.seconds) { losses.toList() shouldBe listOf(MicLoss.SILENT) }
        recorder.stop() shouldNotBe null
    }

    test("the old source is tried again when the new one cannot be had, and without any the recording is safe") {
        var gone = false
        val microphones = FakeMicrophones { _, source -> if (gone || source == 9) null else FakeMicrophone(source, 300) }
        val recorder = recorder(microphones)
        recorder.start(1)
        delay(40)
        recorder.swapSource(9) shouldBe true
        microphones.opened.map { it.source } shouldBe listOf(1, 1)
        delay(40)
        gone = true
        recorder.swapSource(9) shouldBe false
        recorder.isRecording shouldBe true
        samplesOf(recorder.stop()!!).distinct() shouldBe listOf(300)
        microphones.opened.all { it.released } shouldBe true
    }

    test("a stop during the change wins and no microphone stays open") {
        repeat(20) { round ->
            val microphones = FakeMicrophones { attempt, source ->
                if (attempt == 1 || attempt >= 3) FakeMicrophone(source, 300) else null
            }
            val recorder = recorder(microphones)
            recorder.start(1)
            delay(10)
            val swap = async(Dispatchers.Default) { recorder.swapSource(2) }
            delay(110L + round) // around the moment the second microphone is opened
            samplesOf(recorder.stop()!!).distinct() shouldBe listOf(300)
            swap.await()
            recorder.isRecording shouldBe false
            microphones.opened.all { it.released } shouldBe true
        }
    }
})
