/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.dictate

import dev.patrickgold.florisboard.ime.core.InputProfile
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class DictationProfilePolicyTest : FunSpec({
    test("automatic dictation sends no source-language restriction") {
        DictationProfilePolicy.effectiveLanguage("detect", InputProfile.ENGLISH) shouldBe null
        DictationProfilePolicy.effectiveLanguage("detect", InputProfile.MANDARIN) shouldBe null
        DictationProfilePolicy.effectiveLanguage("detect", InputProfile.CANTONESE) shouldBe null
        DictationProfilePolicy.effectiveLanguage("detect", InputProfile.ZHUYIN) shouldBe null
    }

    test("explicit dictation language remains independent from typing profile") {
        DictationProfilePolicy.effectiveLanguage("yue-HK", InputProfile.MANDARIN) shouldBe "yue-HK"
        DictationProfilePolicy.effectiveLanguage("en", InputProfile.ZHUYIN) shouldBe "en"
    }

    test("traditional variants follow effective recognition language") {
        DictationProfilePolicy.traditionalVariant("zh-TW") shouldBe TraditionalChineseVariant.TAIWAN
        DictationProfilePolicy.traditionalVariant("yue-HK") shouldBe TraditionalChineseVariant.HONG_KONG
        DictationProfilePolicy.traditionalVariant("en") shouldBe TraditionalChineseVariant.GENERIC
        DictationProfilePolicy.traditionalVariant("zh-CN") shouldBe TraditionalChineseVariant.TAIWAN
        DictationProfilePolicy.traditionalVariant("yue-CN") shouldBe TraditionalChineseVariant.HONG_KONG
    }

    test("visible Chinese profile repairs a stale or conflicting recognition region") {
        DictationProfilePolicy.traditionalVariant("en", InputProfile.MANDARIN) shouldBe
            TraditionalChineseVariant.TAIWAN
        DictationProfilePolicy.traditionalVariant("zh-CN", InputProfile.CANTONESE) shouldBe
            TraditionalChineseVariant.HONG_KONG
        DictationProfilePolicy.traditionalVariant("yue-CN", InputProfile.ZHUYIN) shouldBe
            TraditionalChineseVariant.TAIWAN
    }

    test("all non-Chinese recognition modes retain a generic Traditional guard") {
        DictationProfilePolicy.traditionalVariant(
            effectiveLanguage = null,
            profile = InputProfile.ENGLISH,
            autoDetect = true,
        ) shouldBe TraditionalChineseVariant.GENERIC
        DictationProfilePolicy.traditionalVariant(
            effectiveLanguage = "en",
            profile = InputProfile.ENGLISH,
            autoDetect = false,
        ) shouldBe TraditionalChineseVariant.GENERIC
        DictationProfilePolicy.traditionalVariant(
            effectiveLanguage = "de",
            profile = null,
            autoDetect = false,
        ) shouldBe TraditionalChineseVariant.GENERIC
        DictationProfilePolicy.traditionalVariant(
            effectiveLanguage = null,
            profile = InputProfile.MANDARIN,
            autoDetect = true,
        ) shouldBe TraditionalChineseVariant.TAIWAN
        DictationProfilePolicy.traditionalVariant(
            effectiveLanguage = null,
            profile = InputProfile.CANTONESE,
            autoDetect = true,
        ) shouldBe TraditionalChineseVariant.HONG_KONG
    }

    test("legacy fallback converts common simplified dictation without touching English") {
        SimplifiedTraditionalFallback.convert("这个软件还没更新 ASD") shouldBe
            "這個軟件還沒更新 ASD"
        SimplifiedTraditionalFallback.convert("我现在在家，他还没回来") shouldBe
            "我現在在家，他還沒回來"
    }
})
