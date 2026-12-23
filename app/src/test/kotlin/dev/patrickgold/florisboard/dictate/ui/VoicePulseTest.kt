/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.ui

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.shouldBeBetween
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.shouldBe
import kotlin.math.ceil

class VoicePulseTest : FunSpec({
    val frame = 1f / 60f

    /** Feeds [seconds] of [voice] and returns how many rings left the dot. */
    fun VoicePulse.speak(seconds: Float, voice: (Float) -> Float): Int {
        var rings = 0
        val before = FloatArray(VoicePulse.MAX_RINGS) { ringProgress(it) }
        for (i in 0 until (seconds / frame).toInt()) {
            step(voice(i * frame), frame)
            for (r in before.indices) {
                val now = ringProgress(r)
                if (now == 0f && before[r] != 0f) rings++
                before[r] = now
                level.shouldBeBetween(0f, 1f, 0f)
            }
        }
        return rings
    }

    /** Two syllables a second, [loud] at their peak. */
    fun syllables(loud: Float) = { t: Float -> if (t % 0.5f < 0.22f) loud else loud * 0.35f }

    test("silence and a whisper send no rings, and silence is fully at rest") {
        val pulse = VoicePulse()
        pulse.speak(3f) { 0f } shouldBe 0
        pulse.isAtRest shouldBe true
        pulse.speak(5f, syllables(0.2f)) shouldBe 0
    }

    test("speech sends rings with its syllables, quiet or loud") {
        VoicePulse().speak(5f, syllables(0.45f)) shouldBeInRange 5..11
        VoicePulse().speak(5f, syllables(0.9f)) shouldBeInRange 9..11
    }

    test("one long loud sound keeps a slow beat instead of falling silent") {
        VoicePulse().speak(6f) { 0.8f } shouldBeGreaterThan 4
    }

    test("rings never outnumber their places, so none disappears halfway") {
        ceil(VoicePulse.RING_LIFE / VoicePulse.RING_GAP).toInt() shouldBe VoicePulse.MAX_RINGS
    }

    test("everything settles within two seconds of the last word") {
        val pulse = VoicePulse()
        pulse.speak(3f, syllables(1f))
        pulse.level shouldBeGreaterThan 0f
        pulse.speak(2f) { 0f }
        pulse.isAtRest shouldBe true
        pulse.level shouldBe 0f
    }
})
