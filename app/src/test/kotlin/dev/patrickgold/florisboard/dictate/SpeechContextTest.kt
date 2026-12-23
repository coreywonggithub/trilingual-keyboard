/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 */

package dev.patrickgold.florisboard.dictate

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SpeechContextTest : FunSpec({
    val mix = SpeechContext.LANGUAGE_MIX

    test("a normal dictation describes the mix of languages, then the style and the custom words") {
        SpeechContext.forFile("gpt-transcribe", null, "Sample sentence. 那話兒") shouldBe "$mix\n\nSample sentence. 那話兒"
        SpeechContext.forFile("gpt-transcribe", null, null) shouldBe mix
        listOf("Cantonese", "Mandarin", "English").all { it in mix } shouldBe true
    }

    test("one chosen language, and models that take a prompt for spoken words, are asked as before") {
        SpeechContext.forFile("gpt-transcribe", "yue-HK", "呢句。") shouldBe "呢句。"
        SpeechContext.forFile("whisper-large-v3", null, "Sample.") shouldBe "Sample."
        SpeechContext.forFile("openai/gpt-transcribe", null, null) shouldBe null
    }

    test("a description handed back for silence never reaches the field") {
        SpeechContext.withoutEcho(mix) shouldBe ""
        SpeechContext.withoutEcho("$mix\n\nThis sentence.") shouldBe "This sentence."
        SpeechContext.withoutEcho(mix.take(90)) shouldBe ""
        SpeechContext.withoutEcho("你好 ${mix.lowercase()}") shouldBe "你好"
        SpeechContext.withoutEcho("嗰個那話兒 is a word") shouldBe "嗰個那話兒 is a word"
    }
})
