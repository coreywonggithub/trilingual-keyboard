/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.provider

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private val OPENAI = ProviderAccount("openai", apiKey = "k")
private fun keyring(vararg accounts: ProviderAccount) = ProviderAccounts(accounts.associateBy { it.providerId })
private fun List<ModelChoice>.lit() = filter { it.selected }.map { it.model }
private fun List<ModelChoice>.providers() = map { it.providerId }.distinct()

class ModelChoicesTest : FunSpec({
    test("with one key, only that provider is listed, its own default lit") {
        val voice = ModelChoices.list(ModelJob.VOICE, keyring(OPENAI), "openai")
        voice.providers() shouldBe listOf("openai")
        voice.lit() shouldBe listOf(ProviderRegistry.OPENAI.defaultTranscriptionModel)
        val words = ModelChoices.list(ModelJob.REWORDING, keyring(OPENAI), "openai")
        words.lit() shouldBe listOf(ProviderRegistry.OPENAI.defaultChatModel)
        (words.size > 1) shouldBe true
    }

    test("every provider with a key is offered, and only one model in the whole list is lit") {
        val accounts = keyring(OPENAI, ProviderAccount("groq", apiKey = "k"), ProviderAccount("gemini"))
        val voice = ModelChoices.list(ModelJob.VOICE, accounts, "groq")
        voice.providers() shouldBe listOf("openai", "groq")
        voice.lit() shouldBe listOf("whisper-large-v3-turbo")
        voice.map { it.providerId to it.model }.let { it.size shouldBe it.toSet().size }
    }

    test("the provider in use is listed even before its key is there, and speech-only ones never reword") {
        ModelChoices.list(ModelJob.VOICE, ProviderAccounts.Empty, "openai").providers() shouldBe listOf("openai")
        val accounts = keyring(OPENAI, ProviderAccount("deepgram", apiKey = "k"), ProviderAccount("anthropic", apiKey = "k"))
        ("deepgram" in ModelChoices.list(ModelJob.REWORDING, accounts, "openai").providers()) shouldBe false
        ("anthropic" in ModelChoices.list(ModelJob.VOICE, accounts, "openai").providers()) shouldBe false
    }

    test("a model typed in the settings leads the list; a known one keeps its place") {
        val typed = keyring(OPENAI.copy(transcriptionModel = "my-model"))
        ModelChoices.list(ModelJob.VOICE, typed, "openai").first().let {
            it.model shouldBe "my-model"
            it.selected shouldBe true
        }
        val order = ModelChoices.list(ModelJob.VOICE, keyring(OPENAI), "openai").map { it.model }
        for (model in order) {
            val picked = ModelChoices.list(ModelJob.VOICE, keyring(OPENAI.copy(transcriptionModel = model)), "openai")
            picked.lit() shouldBe listOf(OpenAiModelRetirements.resolve(ProviderRegistry.OPENAI.baseUrl, model))
        }
    }

    test("with real-time on, the list is the streaming one and changes the streaming model") {
        val accounts = keyring(OPENAI, ProviderAccount("groq", apiKey = "k"))
        val voice = ModelChoices.list(ModelJob.VOICE, accounts, "openai", realtime = true)
        voice.lit() shouldBe listOf(ProviderRegistry.OPENAI.defaultRealtimeModel)
        // Groq cannot stream, so it keeps its normal models.
        voice.filter { it.providerId == "groq" }.any { it.model == "whisper-large-v3-turbo" } shouldBe true
        val other = voice.first { it.providerId == "openai" && !it.selected }
        val after = ModelChoices.choose(ModelJob.VOICE, accounts, other, realtime = true)
        after["openai"]!!.realtimeModel shouldBe other.model
        after["openai"]!!.transcriptionModel shouldBe ""
        ModelChoices.list(ModelJob.VOICE, after, "openai", realtime = true).lit() shouldBe listOf(other.model)
    }

    test("choosing changes that one field and keeps the key and everything else") {
        val account = OPENAI.copy(chatModel = "a", transcriptionModel = "b", realtimeModel = "c", cachedModels = listOf("x"))
        val choice = ModelChoice("openai", "OpenAI", "new", false)
        ModelChoices.choose(ModelJob.REWORDING, keyring(account), choice)["openai"] shouldBe account.copy(chatModel = "new")
        ModelChoices.choose(ModelJob.VOICE, keyring(account), choice)["openai"] shouldBe account.copy(transcriptionModel = "new")
    }

    test("on-device models show only once they are downloaded") {
        val accounts = keyring(OPENAI)
        ("local" in ModelChoices.list(ModelJob.VOICE, accounts, "openai").providers()) shouldBe false
        val some = ModelChoices.list(ModelJob.VOICE, accounts, "openai", downloaded = listOf("whisper-tiny"))
        some.filter { it.providerId == "local" }.map { it.model }.contains("whisper-tiny") shouldBe true
    }

    test("a server of one's own is offered once it has a model, under its own name") {
        val server = ProviderAccount("custom:1", displayName = "Home box", customBaseUrl = "http://localhost/v1", transcriptionModel = "w")
        val voice = ModelChoices.list(ModelJob.VOICE, keyring(OPENAI, server), "openai")
        voice.last().let { it.providerName to it.model } shouldBe ("Home box" to "w")
        ("custom:1" in ModelChoices.list(ModelJob.REWORDING, keyring(OPENAI, server), "openai").providers()) shouldBe false
    }

    test("names are short enough for a narrow list") {
        ModelChoices.shortName("openai/gpt-4o-mini") shouldBe "gpt-4o-mini"
        ModelChoices.shortName("gpt-transcribe") shouldBe "gpt-transcribe"
    }
})
