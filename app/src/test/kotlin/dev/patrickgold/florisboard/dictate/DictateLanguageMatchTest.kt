/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withData
import io.kotest.matchers.shouldBe
import java.util.Locale

/**
 * Guards [DictateLanguages.matchDevice], the lookup behind the one-time seeding of the device/system
 * dictation language on a fresh install (DictateLegacyMigrator.seedDeviceLanguageIfNeeded). The
 * device language must map to a supported code even when the system reports a regional tag such as
 * `de-DE`, otherwise a German user never gets German added to their list.
 */
class DictateLanguageMatchTest : FunSpec({
    context("matchDevice resolves a plain or regional system locale to its base language") {
        withData(
            nameFn = { "${it.first} -> ${it.second}" },
            Locale("de") to "de",
            Locale("de", "DE") to "de",
            Locale("de", "AT") to "de",
            Locale("de", "CH") to "de",
            Locale.GERMANY to "de",
            Locale("en", "US") to "en",
            Locale("fr", "FR") to "fr",
            Locale("pt", "BR") to "pt",
        ) { (locale, expected) ->
            DictateLanguages.matchDevice(locale)?.code shouldBe expected
        }
    }

    context("matchDevice prefers the full BCP-47 tag for regional variants that have their own code") {
        withData(
            nameFn = { "${it.first.toLanguageTag()} -> ${it.second}" },
            Locale.forLanguageTag("zh-CN") to "zh-CN",
            Locale.forLanguageTag("zh-TW") to "zh-TW",
        ) { (locale, expected) ->
            DictateLanguages.matchDevice(locale)?.code shouldBe expected
        }
    }

    context("matchDevice returns null for unsupported languages and never returns detect") {
        withData(
            nameFn = { "locale=<${it.toLanguageTag()}>" },
            Locale.forLanguageTag("xx"),
            Locale("", ""),
        ) { locale ->
            DictateLanguages.matchDevice(locale) shouldBe null
        }
    }

    context("the languages a model is told to expect") {
        val seven = listOf("zh-TW", "yue-HK", "en", "fr", "ja", "de", "es")

        test("all that were picked go along while nothing is chosen") {
            DictateLanguages.expectedLanguages("detect", "detect,zh-TW,yue-HK,en,fr,ja,de,es") shouldBe seven
        }
        test("a chosen language is never widened") {
            DictateLanguages.expectedLanguages("fr", "detect,zh-TW,yue-HK,en,fr,ja,de,es") shouldBe emptyList()
        }
        test("one language, none, or a wish list say nothing") {
            DictateLanguages.expectedLanguages("detect", "detect,de") shouldBe emptyList()
            DictateLanguages.expectedLanguages("detect", "detect") shouldBe emptyList()
            DictateLanguages.expectedLanguages("detect", DictateLanguages.serializeSelection(DictateLanguages.all)) shouldBe
                emptyList()
        }
        test("listening for all again needs detection in the list, and leaves the rest alone") {
            DictateLanguages.withDetect("en,ko") shouldBe "detect,en,ko"
            DictateLanguages.withDetect("zh-TW,detect,en") shouldBe "zh-TW,detect,en"
        }
        test("the update adds what is missing and keeps what was picked, in its order") {
            DictateLanguages.withSpoken("detect,en,fr") shouldBe "detect,en,fr,zh-TW,yue-HK"
            DictateLanguages.withSpoken("en,ko,detect,de") shouldBe "en,ko,detect,de,zh-TW,yue-HK"
            DictateLanguages.withSpoken(DictateLanguages.withSpoken("")) shouldBe "detect,zh-TW,yue-HK,en"
        }
    }
})
