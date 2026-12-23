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

import java.time.LocalDate

/**
 * The OpenAI models being switched off, and what to send in their place.
 *
 * Rewording and auto-formatting may run on OpenAI with gpt-4o-mini, which OpenAI switches off on
 * 2027-01-14. Rather than wait for a failed dictation on the day, every request to OpenAI's own endpoint
 * that names a retiring model is sent with the replacement OpenAI names. Matching on the endpoint, not the
 * provider preset, keeps a self-hosted server that calls its model `whisper-1` untouched.
 *
 * The dates and replacements are upstream's (DevEmperor/DictateKeyboard ModelCatalog, #503), read from
 * OpenAI's deprecations page on 2026-12-02, when every replacement was in `/v1/models`. gpt-4.1-nano maps
 * to gpt-6-luna like the rest of its family, the replacement upstream names for all five.
 */
object OpenAiModelRetirements {
    const val OPENAI_BASE_URL = "https://api.openai.com/v1/"

    data class Retirement(
        val model: String,
        val switchesOff: LocalDate,
        val replacement: String,
        val aliases: Set<String> = emptySet(),
    ) {
        fun matches(id: String): Boolean =
            model.equals(id, ignoreCase = true) || aliases.any { it.equals(id, ignoreCase = true) }
    }

    private val OCT_23 = LocalDate.of(2026, 10, 23)
    private val DEC_11 = LocalDate.of(2026, 12, 11)
    private val JAN_14 = LocalDate.of(2027, 1, 14)
    private val JAN_20 = LocalDate.of(2027, 1, 20)
    private val FEB_26 = LocalDate.of(2027, 2, 26)

    const val LUNA = "gpt-6-luna"
    const val TRANSCRIBE = "gpt-transcribe"

    val ALL: List<Retirement> = listOf(
        Retirement("gpt-5", DEC_11, "gpt-6.2-sol", setOf("gpt-5-2025-08-07")),
        Retirement("gpt-5-mini", DEC_11, "gpt-6.1-terra", setOf("gpt-5-mini-2025-08-07")),
        Retirement("gpt-5-nano", DEC_11, LUNA, setOf("gpt-5-nano-2025-08-07")),
        Retirement("gpt-5-pro", DEC_11, "gpt-6.2-sol", setOf("gpt-5-pro-2025-10-06")),
        Retirement("o3", DEC_11, "gpt-6.2-sol", setOf("o3-2025-04-16")),
        Retirement("o3-pro", DEC_11, "gpt-6.2-sol", setOf("o3-pro-2025-06-10")),
        Retirement("gpt-4o", JAN_14, LUNA, setOf("gpt-4o-2024-08-06", "gpt-4o-2024-11-20")),
        Retirement("gpt-4o-mini", JAN_14, LUNA, setOf("gpt-4o-mini-2024-07-18")),
        Retirement("gpt-4.1", JAN_14, LUNA, setOf("gpt-4.1-2025-04-14")),
        Retirement("gpt-4.1-mini", JAN_14, LUNA, setOf("gpt-4.1-mini-2025-04-14")),
        Retirement("gpt-4.1-nano", OCT_23, LUNA, setOf("gpt-4.1-nano-2025-04-14")),
        Retirement("gpt-4o-mini-transcribe-2025-03-20", JAN_20, TRANSCRIBE),
        Retirement("whisper-1", FEB_26, TRANSCRIBE),
        Retirement("gpt-4o-transcribe", FEB_26, TRANSCRIBE),
        Retirement("gpt-4o-mini-transcribe", FEB_26, TRANSCRIBE, setOf("gpt-4o-mini-transcribe-2025-12-15")),
        Retirement("gpt-4o-transcribe-diarize", FEB_26, TRANSCRIBE),
    )

    fun isOpenAiEndpoint(baseUrl: String): Boolean {
        val normalized = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        return normalized.equals(OPENAI_BASE_URL, ignoreCase = true)
    }

    /** The retirement [model] falls under when it is sent to [baseUrl], or null. */
    fun find(baseUrl: String, model: String): Retirement? {
        if (!isOpenAiEndpoint(baseUrl)) return null
        val id = model.trim()
        return ALL.firstOrNull { it.matches(id) }
    }

    /** The model to send to [baseUrl]: the replacement for a retiring OpenAI model, else [model] itself. */
    fun resolve(baseUrl: String, model: String): String = find(baseUrl, model)?.replacement ?: model

    /** The model to send to OpenAI's realtime socket, which is always OpenAI's own. */
    fun resolveRealtime(model: String): String = resolve(OPENAI_BASE_URL, model)

    /**
     * What a reasoning model takes, measured by upstream with the app's own requests (2026-10-16 and the
     * provider check of 2026-11-04 and 2026-12-02). [sentByDefault] goes out when the account asks for
     * nothing: Luna thinks like medium when the field is omitted, 2 to 7 s per rewording, and at none
     * answers in about 1 s with list and paragraph cues set as reliably as gpt-4o-mini.
     */
    private data class ReasoningSpec(val values: List<String>, val sentByDefault: String? = null)

    private val SCALE = listOf("none", "minimal", "low", "medium", "high", "xhigh", "max")

    private val REASONING = mapOf(
        LUNA to ReasoningSpec(listOf("none", "low", "medium", "high", "xhigh"), sentByDefault = "none"),
        // "none" is refused by name; omitted, it uses OpenAI's own default.
        "gpt-6.2-sol" to ReasoningSpec(listOf("low", "medium", "high", "xhigh")),
    )

    /**
     * The `reasoning_effort` to send with [model] to [baseUrl], given what the account asked for. Nothing
     * asked: the model's measured default. A word the model refuses, such as "minimal" for Luna: the
     * nearest it takes below it, else its default. A word outside the known scale passes through, and the
     * client's retry without the field still covers a refusal.
     */
    fun reasoningEffort(baseUrl: String, model: String, requested: String?): String? {
        if (!isOpenAiEndpoint(baseUrl)) return requested
        val spec = REASONING[model.trim().lowercase()] ?: return requested
        val asked = requested?.trim()?.lowercase()?.ifBlank { null } ?: return spec.sentByDefault
        if (asked in spec.values) return asked
        val index = SCALE.indexOf(asked)
        if (index < 0) return requested
        for (i in index downTo 0) {
            if (SCALE[i] in spec.values) return SCALE[i]
        }
        return spec.sentByDefault
    }
}
