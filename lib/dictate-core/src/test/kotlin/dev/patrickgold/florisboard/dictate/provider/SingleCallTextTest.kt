/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.dictate.provider

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SingleCallTextTest : FunSpec({
    test("unwraps gpt audio final_text object") {
        unwrapSingleCallText("""{"final_text":"It worked, but some things are strange."}""") shouldBe
            "It worked, but some things are strange."
    }

    test("unwraps a fenced single-field object") {
        unwrapSingleCallText(
            """
            ```json
            {"final_text":"我哋而家去 ASD。"}
            ```
            """.trimIndent(),
        ) shouldBe "我哋而家去 ASD。"
    }

    test("preserves unknown and multi-field json") {
        val unknown = """{"language":"en"}"""
        val multiple = """{"final_text":"Hello","language":"en"}"""
        unwrapSingleCallText(unknown) shouldBe unknown
        unwrapSingleCallText(multiple) shouldBe multiple
    }

    test("preserves ordinary text") {
        unwrapSingleCallText("It worked, but some things are strange.") shouldBe
            "It worked, but some things are strange."
    }

    test("classifies dedicated transcription models separately from audio chat") {
        isDedicatedTranscriptionModel("gpt-live-transcribe") shouldBe true
        isDedicatedTranscriptionModel("gpt-transcribe") shouldBe true
        isDedicatedTranscriptionModel("openai/gpt-4o-mini-transcribe") shouldBe true
        isDedicatedTranscriptionModel("qwen/qwen3-asr-flash") shouldBe true
        isDedicatedTranscriptionModel("whisper-1") shouldBe true
        isDedicatedTranscriptionModel("gpt-audio-1.5") shouldBe false
        isDedicatedTranscriptionModel("google/gemini-2.5-flash") shouldBe false
    }
})
