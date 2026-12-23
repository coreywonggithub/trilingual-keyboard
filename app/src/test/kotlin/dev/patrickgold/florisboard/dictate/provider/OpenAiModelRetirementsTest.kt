/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.dictate.provider

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withData
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class OpenAiModelRetirementsTest : FunSpec({
    val openai = OpenAiModelRetirements.OPENAI_BASE_URL

    context("a retiring model sent to OpenAI goes out as its replacement") {
        withData(
            nameFn = { "${it.first} -> ${it.second}" },
            "gpt-4o-mini" to "gpt-6-luna",
            "GPT-4o-mini" to "gpt-6-luna",
            " gpt-4o-mini " to "gpt-6-luna",
            "gpt-4o-mini-2024-07-18" to "gpt-6-luna",
            "gpt-4o" to "gpt-6-luna",
            "gpt-4.1" to "gpt-6-luna",
            "gpt-4.1-mini" to "gpt-6-luna",
            "gpt-4.1-nano" to "gpt-6-luna",
            "gpt-5" to "gpt-6.2-sol",
            "o3" to "gpt-6.2-sol",
            "whisper-1" to "gpt-transcribe",
            "gpt-4o-transcribe" to "gpt-transcribe",
            "gpt-4o-mini-transcribe" to "gpt-transcribe",
            "gpt-4o-mini-transcribe-2025-12-15" to "gpt-transcribe",
        ) { (model, expected) ->
            OpenAiModelRetirements.resolve(openai, model) shouldBe expected
        }
    }

    test("the trailing slash of OpenAI's address does not matter") {
        OpenAiModelRetirements.resolve("https://api.openai.com/v1", "gpt-4o-mini") shouldBe "gpt-6-luna"
    }

    test("current models are sent as they are") {
        listOf("gpt-6-luna", "gpt-6.2-sol", "gpt-transcribe", "gpt-live-transcribe", "gpt-realtime-whisper")
            .forEach { OpenAiModelRetirements.resolve(openai, it) shouldBe it }
    }

    test("no other endpoint is touched: a home Whisper server, OpenRouter, a proxy") {
        listOf(
            "https://whisper.example.test/v1/",
            "http://192.0.2.20:8000/v1/",
            ProviderRegistry.OPENROUTER.baseUrl,
            "https://api.openai.com.proxy.example/v1/",
        ).forEach { url ->
            OpenAiModelRetirements.resolve(url, "whisper-1") shouldBe "whisper-1"
            OpenAiModelRetirements.resolve(url, "gpt-4o-mini") shouldBe "gpt-4o-mini"
            OpenAiModelRetirements.find(url, "gpt-4o-mini").shouldBeNull()
        }
        OpenAiModelRetirements.resolve(ProviderRegistry.OPENROUTER.baseUrl, "openai/gpt-4o-mini") shouldBe
            "openai/gpt-4o-mini"
    }

    context("Luna's reasoning effort: none unless the account asks, and only words it takes") {
        withData(
            nameFn = { "${it.first} -> ${it.second}" },
            null to "none",
            "" to "none",
            "minimal" to "none",
            "none" to "none",
            "low" to "low",
            "MEDIUM" to "medium",
            "high" to "high",
            "xhigh" to "xhigh",
            "max" to "xhigh",
            "turbo" to "turbo",
        ) { (asked, expected) ->
            OpenAiModelRetirements.reasoningEffort(openai, "gpt-6-luna", asked) shouldBe expected
        }
    }

    test("sol refuses none, so nothing asked or too little asked sends no field") {
        OpenAiModelRetirements.reasoningEffort(openai, "gpt-6.2-sol", null).shouldBeNull()
        OpenAiModelRetirements.reasoningEffort(openai, "gpt-6.2-sol", "minimal").shouldBeNull()
        OpenAiModelRetirements.reasoningEffort(openai, "gpt-6.2-sol", "high") shouldBe "high"
    }

    test("reasoning is passed through for other models and other endpoints") {
        OpenAiModelRetirements.reasoningEffort(openai, "gpt-transcribe", null).shouldBeNull()
        OpenAiModelRetirements.reasoningEffort("https://whisper.example.test/v1/", "gpt-6-luna", null)
            .shouldBeNull()
        OpenAiModelRetirements.reasoningEffort("https://whisper.example.test/v1/", "x", "minimal") shouldBe
            "minimal"
    }

    test("the OpenAI preset offers and defaults to no retiring model") {
        val preset = ProviderRegistry.OPENAI
        val offered = listOfNotNull(
            preset.defaultChatModel, preset.defaultTranscriptionModel, preset.defaultRealtimeModel,
        ) + preset.curatedChatModels + preset.curatedTranscriptionModels + preset.curatedRealtimeModels
        offered.filter { OpenAiModelRetirements.find(openai, it) != null } shouldBe emptyList()
        preset.defaultChatModel shouldBe "gpt-6-luna"
        preset.defaultTranscriptionModel shouldBe "gpt-transcribe"
    }
})
