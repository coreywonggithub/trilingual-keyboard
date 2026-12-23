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

package dev.patrickgold.florisboard.ime.core

import dev.patrickgold.florisboard.lib.FlorisLocale
import dev.patrickgold.florisboard.ime.keyboard.extCoreLayout
import dev.patrickgold.florisboard.ime.nlp.latin.LatinLanguageProvider
import dev.patrickgold.florisboard.ime.nlp.pinyin.TrilingualPinyinProvider

/**
 * The first-class typing profiles exposed by the keyboard toolbar.
 *
 * A profile is deliberately identified by language, not by physical layout. Mandarin and
 * Cantonese can therefore both use a QWERTY layout while selecting different conversion engines,
 * dictionaries, and adaptive-learning stores.
 */
enum class InputProfile(
    val badge: String,
    val languageTag: String,
    /** Speech-recognition hint used when Dictate itself is left on automatic detection. */
    val dictationLanguageCode: String,
    internal val stableSubtypeId: Long,
) {
    ENGLISH("EN", "en-US", "en", -8_101L),
    MANDARIN("國", "zh-TW", "zh-TW", -8_102L),
    CANTONESE("粵", "yue-HK", "yue-HK", -8_103L),
    ZHUYIN("注", "zh-Bopo-TW", "zh-TW", -8_104L),
    ;

    val usesChineseConversion: Boolean
        get() = this != ENGLISH

    /**
     * 國 and 注 are two input methods for the same Mandarin vocabulary. They deliberately share
     * candidate-selection learning and user-taught phrases; 粵 remains isolated because its wording
     * and preferred phrase rankings are different.
     */
    val learningProfile: InputProfile
        get() = if (this == ZHUYIN) MANDARIN else this

    fun matchesLanguageTag(languageTag: String): Boolean {
        val normalized = languageTag.replace('_', '-').lowercase()
        val language = normalized.substringBefore('-')
        val isBopomofo = normalized.split('-').any { it == "bopo" }
        return when (this) {
            ENGLISH -> language == "en"
            MANDARIN -> language == "zh" && !isBopomofo
            CANTONESE -> language == "yue"
            ZHUYIN -> language == "zh" && isBopomofo
        }
    }

    fun matches(subtype: Subtype): Boolean = matchesLanguageTag(subtype.primaryLocale.languageTag())

    fun createDefaultSubtype(): Subtype = Subtype.DEFAULT.copy(
        id = stableSubtypeId,
        primaryLocale = FlorisLocale.fromTag(languageTag),
        nlpProviders = when (this) {
            ENGLISH -> SubtypeNlpProviderMap()
            MANDARIN, CANTONESE, ZHUYIN -> SubtypeNlpProviderMap(
                spelling = TrilingualPinyinProvider.ProviderId,
                suggestion = TrilingualPinyinProvider.ProviderId,
            )
        },
        layoutMap = when (this) {
            ZHUYIN -> Subtype.DEFAULT.layoutMap.copy(characters = extCoreLayout("zhuyin_daqian"))
            else -> Subtype.DEFAULT.layoutMap
        },
    )

    companion object {
        fun fromLanguageTag(languageTag: String): InputProfile? = entries.firstOrNull {
            it.matchesLanguageTag(languageTag)
        }

        fun from(subtype: Subtype): InputProfile? = fromLanguageTag(subtype.primaryLocale.languageTag())
    }
}

val DefaultInputProfiles: Set<InputProfile> = linkedSetOf(
    InputProfile.ENGLISH,
    InputProfile.MANDARIN,
    InputProfile.CANTONESE,
)

val ZhuyinInputProfiles: Set<InputProfile> = linkedSetOf(
    InputProfile.ENGLISH,
    InputProfile.ZHUYIN,
)

fun parseEnabledInputProfiles(raw: String): Set<InputProfile> {
    val requested = raw.split(',').mapNotNull { name ->
        InputProfile.entries.firstOrNull { it.name == name.trim() }
    }.toSet()
    return if (requested.isEmpty()) DefaultInputProfiles else InputProfile.entries.filterTo(linkedSetOf()) {
        it in requested
    }
}

fun serializeEnabledInputProfiles(profiles: Set<InputProfile>): String =
    InputProfile.entries.filter(profiles::contains).joinToString(separator = ",", transform = InputProfile::name)

/**
 * Selects the subtype backing [profile]. Keeping this operation pure makes the no-cross-profile
 * guarantee easy to test before a profile switch reaches Android preferences or the IME UI.
 */
fun Iterable<Subtype>.subtypeFor(profile: InputProfile): Subtype? = firstOrNull(profile::matches)

/**
 * Adds any missing first-class profiles without replacing or reordering a user's existing subtype.
 */
fun Iterable<Subtype>.withRequiredInputProfiles(): List<Subtype> {
    val merged = toMutableList()
    InputProfile.entries.forEach { profile ->
        if (merged.subtypeFor(profile) == null) {
            merged += profile.createDefaultSubtype()
        }
    }
    return merged
}

/**
 * Upgrades only Chinese profiles that still use the inherited Latin provider. A user who explicitly
 * chose another Chinese provider remains untouched.
 */
fun Iterable<Subtype>.withTrilingualPinyinProviders(): List<Subtype> = map { subtype ->
    val profile = InputProfile.from(subtype)
    val isChineseProfile = profile?.usesChineseConversion == true
    val stillLatin = subtype.nlpProviders.suggestion == LatinLanguageProvider.ProviderId
    if (isChineseProfile && stillLatin) {
        subtype.copy(
            nlpProviders = SubtypeNlpProviderMap(
                spelling = TrilingualPinyinProvider.ProviderId,
                suggestion = TrilingualPinyinProvider.ProviderId,
            ),
        )
    } else {
        subtype
    }
}
