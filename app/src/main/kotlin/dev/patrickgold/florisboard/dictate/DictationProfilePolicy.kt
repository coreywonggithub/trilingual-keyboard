/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.dictate

import dev.patrickgold.florisboard.ime.core.InputProfile
import java.util.Locale

/** Regional Traditional-Chinese form to enforce on finished Chinese dictation. */
internal enum class TraditionalChineseVariant {
    /** Script-only safeguard for genuine auto-detection, without choosing Taiwan/Hong Kong vocabulary. */
    GENERIC,
    TAIWAN,
    HONG_KONG,
}

/**
 * Keeps typing profiles and explicitly selected dictation languages independent. "Detect automatically"
 * is literal: it returns null so providers can identify English, Mandarin, Cantonese, and code-switching
 * from the recording itself. An explicit Dictate language remains an optional recognition hint.
 */
internal object DictationProfilePolicy {
    @Suppress("UNUSED_PARAMETER")
    fun effectiveLanguage(configuredLanguage: String?, profile: InputProfile?): String? {
        val configured = configuredLanguage?.takeIf { it.isNotBlank() }
        return configured?.takeUnless { it == DictateLanguages.DETECT }
    }

    @Suppress("UNUSED_PARAMETER")
    fun traditionalVariant(
        effectiveLanguage: String?,
        profile: InputProfile? = null,
        autoDetect: Boolean = false,
    ): TraditionalChineseVariant {
        // The visible typing profile is the clearest statement of the desired written script. This
        // also repairs upgrades that saved Mandarin (CN) / Cantonese (CN) as the recognition hint.
        when (profile) {
            InputProfile.MANDARIN, InputProfile.ZHUYIN -> return TraditionalChineseVariant.TAIWAN
            InputProfile.CANTONESE -> return TraditionalChineseVariant.HONG_KONG
            InputProfile.ENGLISH, null -> Unit
        }

        val normalized = effectiveLanguage?.replace('_', '-')?.lowercase(Locale.ROOT)
            ?: return TraditionalChineseVariant.GENERIC
        return when {
            normalized == "zh-hk" || normalized == "zh-hant-hk" || normalized.startsWith("yue") ->
                TraditionalChineseVariant.HONG_KONG
            normalized == "zh" || normalized.startsWith("zh-") || normalized == "cmn" ||
                normalized.startsWith("cmn-") -> TraditionalChineseVariant.TAIWAN
            // The private trilingual build always protects any Han text returned while EN or another
            // non-Chinese hint is active. ICU leaves Latin/code-switching untouched, so Mandarin heard
            // under the EN recording badge can never leak Simplified Chinese into the final result.
            else -> TraditionalChineseVariant.GENERIC
        }
    }
}
