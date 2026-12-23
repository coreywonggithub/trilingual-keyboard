/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.nlp.pinyin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/**
 * Regression for silent data loss on a tap, caught on device: typing `yourenhua` (有人話) correctly and
 * tapping 有 discarded `renhua` and started no teaching chain.
 *
 * 有 reached the list twice — once from librime as a full candidate for the whole nine-letter input,
 * once from the character lane as a partial consuming only `you`. Full candidates are emitted first,
 * so `distinctBy { text }` kept the destructive one and dropped the useful one.
 */
class PartialFormPreferenceTest : FunSpec({
    test("a character available as a partial is not also offered as a full commit") {
        val full = listOf("有", "有文化", "有人話")

        val kept = dropFullFormsAvailableAsPartial(full, setOf("有")) { it }

        kept shouldBe listOf("有文化", "有人話")
    }

    test("candidates with no partial form are untouched") {
        val full = listOf("有文化", "有人話")

        val kept = dropFullFormsAvailableAsPartial(full, setOf("有")) { it }

        kept shouldBe listOf("有文化", "有人話")
    }

    test("no partial lane means the full list passes through unchanged") {
        val full = listOf("有", "有文化")

        val kept = dropFullFormsAvailableAsPartial(full, emptySet()) { it }

        kept shouldBe full
    }

    test("every partial-backed text is removed, not just the first") {
        val full = listOf("有", "人", "有人話", "話")

        val kept = dropFullFormsAvailableAsPartial(full, setOf("有", "人", "話")) { it }

        kept shouldBe listOf("有人話")
    }
})
