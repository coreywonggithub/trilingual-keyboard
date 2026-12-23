/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.nlp.pinyin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe

class ChineseContextModelTest : FunSpec({
    test("context stops at sentence punctuation and is bounded by code points") {
        contextTail("上一句。這是GPU和中文") shouldBe "這是GPU和中文"
        contextTail("1234567890中文", maxCodePoints = 4) shouldBe "90中文"
    }

    test("longest useful suffix is scored alongside sparse fallbacks") {
        contextSuffixes("我想輸入") shouldContainExactly listOf("我想輸入", "輸入", "入")
        contextSuffixes("中") shouldContainExactly listOf("中")
    }

    test("repeated and longer context evidence receives a bounded ranking boost") {
        (contextualTransitionBoost(8, 4) > contextualTransitionBoost(1, 4)) shouldBe true
        (contextualTransitionBoost(8, 4) > contextualTransitionBoost(8, 1)) shouldBe true
        contextualTransitionBoost(100_000, 4) shouldBe 520
    }
})
