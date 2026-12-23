/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.ui

import dev.patrickgold.florisboard.dictate.DictateController
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private const val FRAME = 1f / 60f

private fun LightMotion.run(mode: LightMode, level: Float, seconds: Float) {
    repeat((seconds / FRAME).toInt()) { step(mode, level, FRAME) }
}

class LightMotionTest : FunSpec({
    test("it breathes for a moment after waking, then holds still so an open keyboard costs nothing") {
        val light = LightMotion()
        light.isAtRest(LightMode.RESTING) shouldBe true
        light.wake()
        light.isAtRest(LightMode.RESTING) shouldBe false
        light.run(LightMode.RESTING, 0f, 1f)
        val early = light.turn
        (early > 0f) shouldBe true
        light.run(LightMode.RESTING, 0f, LightMotion.AWAKE_SECONDS + 0.5f)
        light.isAtRest(LightMode.RESTING) shouldBe true
        val stopped = light.turn
        light.step(LightMode.RESTING, 0f, FRAME)
        light.turn shouldBe stopped
    }

    test("it never rests while listening or working, and melts from one into the other") {
        val light = LightMotion()
        light.run(LightMode.LISTENING, 0.6f, 2f)
        light.listening shouldBe 1f
        light.working shouldBe 0f
        light.isAtRest(LightMode.LISTENING) shouldBe false
        light.step(LightMode.WORKING, 0f, FRAME)
        (light.listening in 0.5f..0.99f) shouldBe true
        (light.working in 0.01f..0.5f) shouldBe true
        light.run(LightMode.WORKING, 0f, 2f)
        light.listening shouldBe 0f
        light.working shouldBe 1f
        light.isAtRest(LightMode.WORKING) shouldBe false
    }

    test("it follows the voice only while listening, and settles after dictation") {
        val light = LightMotion()
        light.run(LightMode.LISTENING, 0.8f, 1f)
        (light.voice.level > 0.6f) shouldBe true
        light.run(LightMode.WORKING, 0.8f, 1.5f)
        light.voice.level shouldBe 0f
        light.run(LightMode.RESTING, 0f, LightMotion.AWAKE_SECONDS + 2f)
        light.isAtRest(LightMode.RESTING) shouldBe true
    }

    test("every state of the dictation has its light") {
        lightMode(DictateController.UiState.Idle) shouldBe LightMode.RESTING
        lightMode(DictateController.UiState.Recording(0L)) shouldBe LightMode.LISTENING
        lightMode(DictateController.UiState.Recording(0L, paused = true)) shouldBe LightMode.RESTING
    }

    val bar = 43f / 2f

    test("in the bar it is as tall as the lit language at rest, smaller while listening, and big again while it works") {
        val light = LightSize.Corner
        for (breath in listOf(0f, 1f)) (2 * light.body(1f, 0f, 0f, breath, 0f, bar) in 31f..35f) shouldBe true
        for (voice in listOf(0f, 1f)) (2 * light.body(0f, 1f, 0f, 0f, voice, bar) in 22f..27f) shouldBe true
        (2 * light.body(0f, 0f, 1f, 0f, 0f, bar) in 31f..35f) shouldBe true
    }

    test("nothing of it is cut off by the bar while it listens or works, however loud the voice") {
        val light = LightSize.Corner
        for (step in 0..10) {
            val voice = step / 10f
            val widest = light.body(0f, 1f, 0f, 0f, voice, bar) * (1f + (BLOB_MAX_RADIUS - 1f) * light.wobble(0f, 1f, 0f, voice))
            // Also leaves the rings room to travel.
            (widest <= bar - 5f) shouldBe true
        }
        val working = light.body(0f, 0f, 1f, 0f, 0f, bar)
        (working * BLOB_MAX_RADIUS <= bar) shouldBe true
        for (i in WorkingColors.order) for (step in 0..20) {
            val out = WorkingColors.spot(i, step / 20f).getDistance()
            (out < 0.8f && bar / working - out > 0.4f) shouldBe true
        }
    }

    test("the middle light listens as big as it always did") {
        val light = LightSize.Middle
        (light.body(0f, 1f, 0f, 0f, 0f, 32f) in 20f..20.5f) shouldBe true
        (light.body(0f, 1f, 0f, 0f, 1f, 32f) in 26.5f..27f) shouldBe true
        light.ringStart shouldBe 22f
    }

    test("the working colors are all drawn and their loop has no seam") {
        WorkingColors.order.sorted() shouldBe WorkingColors.around.indices.toList()
        for (i in WorkingColors.order) {
            ((WorkingColors.spot(i, 0f) - WorkingColors.spot(i, 1f)).getDistance() < 0.001f) shouldBe true
        }
    }
})
