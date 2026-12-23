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
import dev.patrickgold.florisboard.ime.nlp.latin.LatinLanguageProvider
import dev.patrickgold.florisboard.ime.nlp.pinyin.TrilingualPinyinProvider
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withData
import io.kotest.matchers.shouldBe

class InputProfileTest : FunSpec({
    context("language tags map to independent first-class profiles") {
        withData(
            nameFn = { "${it.first} -> ${it.second}" },
            "en-US" to InputProfile.ENGLISH,
            "EN_gb" to InputProfile.ENGLISH,
            "zh-TW" to InputProfile.MANDARIN,
            "zh_HK" to InputProfile.MANDARIN,
            "yue-HK" to InputProfile.CANTONESE,
            "YUE_hant_HK" to InputProfile.CANTONESE,
            "zh-Bopo-TW" to InputProfile.ZHUYIN,
        ) { (tag, expected) ->
            InputProfile.fromLanguageTag(tag) shouldBe expected
        }
    }

    test("Cantonese never falls through to the Mandarin profile") {
        InputProfile.MANDARIN.matchesLanguageTag("yue-HK") shouldBe false
        InputProfile.CANTONESE.matchesLanguageTag("zh-TW") shouldBe false
        InputProfile.MANDARIN.matchesLanguageTag("zh-Bopo-TW") shouldBe false
        InputProfile.ZHUYIN.matchesLanguageTag("zh-TW") shouldBe false
    }

    test("Mandarin and Zhuyin share learning while Cantonese stays isolated") {
        InputProfile.MANDARIN.learningProfile shouldBe InputProfile.MANDARIN
        InputProfile.ZHUYIN.learningProfile shouldBe InputProfile.MANDARIN
        InputProfile.CANTONESE.learningProfile shouldBe InputProfile.CANTONESE
    }

    test("unknown languages do not silently select another profile") {
        InputProfile.fromLanguageTag("ja-JP") shouldBe null
        InputProfile.fromLanguageTag("") shouldBe null
    }

    test("profile selection ignores the shared physical keyboard layout") {
        val english = Subtype.DEFAULT.copy(id = 1, primaryLocale = FlorisLocale.fromTag("en-US"))
        val mandarin = Subtype.DEFAULT.copy(id = 2, primaryLocale = FlorisLocale.fromTag("zh-TW"))
        val cantonese = Subtype.DEFAULT.copy(id = 3, primaryLocale = FlorisLocale.fromTag("yue-HK"))
        val zhuyin = Subtype.DEFAULT.copy(id = 4, primaryLocale = FlorisLocale.fromTag("zh-Bopo-TW"))
        val subtypes = listOf(english, mandarin, cantonese, zhuyin)

        subtypes.subtypeFor(InputProfile.ENGLISH)?.id shouldBe 1
        subtypes.subtypeFor(InputProfile.MANDARIN)?.id shouldBe 2
        subtypes.subtypeFor(InputProfile.CANTONESE)?.id shouldBe 3
        subtypes.subtypeFor(InputProfile.ZHUYIN)?.id shouldBe 4
    }

    test("required profiles are seeded without replacing existing user subtypes") {
        val customEnglish = Subtype.DEFAULT.copy(id = 42, primaryLocale = FlorisLocale.fromTag("en-GB"))
        val existing = listOf(customEnglish)
        val merged = existing.withRequiredInputProfiles()

        merged.first() shouldBe customEnglish
        merged.size shouldBe 4
        merged.subtypeFor(InputProfile.ENGLISH)?.id shouldBe 42
        merged.subtypeFor(InputProfile.MANDARIN)?.primaryLocale?.languageTag() shouldBe "zh-TW"
        merged.subtypeFor(InputProfile.CANTONESE)?.primaryLocale?.languageTag() shouldBe "yue-HK"
        merged.subtypeFor(InputProfile.ZHUYIN)?.primaryLocale?.languageTag()?.lowercase() shouldBe "zh-bopo-tw"
    }

    test("seeding is idempotent") {
        val once = emptyList<Subtype>().withRequiredInputProfiles()
        once.withRequiredInputProfiles() shouldBe once
    }

    test("Chinese profiles migrate off Latin without changing English") {
        val existing = emptyList<Subtype>().withRequiredInputProfiles().map { subtype ->
            subtype.copy(nlpProviders = SubtypeNlpProviderMap())
        }
        val migrated = existing.withTrilingualPinyinProviders()

        migrated.subtypeFor(InputProfile.ENGLISH)?.nlpProviders?.suggestion shouldBe
            LatinLanguageProvider.ProviderId
        migrated.subtypeFor(InputProfile.MANDARIN)?.nlpProviders?.suggestion shouldBe
            TrilingualPinyinProvider.ProviderId
        migrated.subtypeFor(InputProfile.CANTONESE)?.nlpProviders?.suggestion shouldBe
            TrilingualPinyinProvider.ProviderId
        migrated.subtypeFor(InputProfile.ZHUYIN)?.nlpProviders?.suggestion shouldBe
            TrilingualPinyinProvider.ProviderId
    }

    test("an explicitly selected non-Latin Chinese provider is preserved") {
        val customProvider = "example.custom.chinese"
        val mandarin = InputProfile.MANDARIN.createDefaultSubtype().copy(
            nlpProviders = SubtypeNlpProviderMap(customProvider, customProvider),
        )

        listOf(mandarin).withTrilingualPinyinProviders().single() shouldBe mandarin
    }

    test("typing-mode presets and custom ordering are stable") {
        parseEnabledInputProfiles("") shouldBe DefaultInputProfiles
        parseEnabledInputProfiles("ZHUYIN,ENGLISH") shouldBe linkedSetOf(
            InputProfile.ENGLISH, InputProfile.ZHUYIN,
        )
        serializeEnabledInputProfiles(ZhuyinInputProfiles) shouldBe "ENGLISH,ZHUYIN"
    }
})
