/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.nlp.pinyin

import dev.patrickgold.florisboard.ime.core.InputProfile
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class PersonalPhrasesTest : FunSpec({
    test("a phrase is kept as its plain reading and its text") {
        PersonalPhrases.row("ni hao", " 你好 ") shouldBe "nihao\t你好"
        PersonalPhrases.row("nihao", "你\t好") shouldBe "nihao\t你 好"
    }

    test("a phrase without a reading or without text is refused") {
        PersonalPhrases.row(" ", "你好") shouldBe null
        PersonalPhrases.row("nihao", "  ") shouldBe null
    }

    test("國 and 注 share one list, 粵 has its own") {
        PersonalPhrases.key(InputProfile.ZHUYIN) shouldBe PersonalPhrases.key(InputProfile.MANDARIN)
        (PersonalPhrases.key(InputProfile.CANTONESE) == PersonalPhrases.key(InputProfile.MANDARIN)) shouldBe false
    }
})
