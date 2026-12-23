/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.nlp.pinyin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import java.io.StringReader

/**
 * Regression for the adjacent-key slip caught on device: typing `youyige` (有一個) but hitting the
 * neighbouring `u`, producing `youyuge`.
 *
 * The whole-code corrector cannot reach this, because 有一個 is not a dictionary code at all — it only
 * exists as the segmentation `you|yige`. And `youyuge` segments perfectly well into legal nonsense, so
 * nothing ever failed and no correction was attempted. These tests pin the behaviour of the slip-aware
 * segmenter that closes that gap.
 */
class KeySlipSegmentationTest : FunSpec({
    fun lexicon(vararg rows: String): PinyinLexicon =
        PinyinLexicon.parse(StringReader(rows.joinToString("\n")))

    // Weights mirror the real corpus closely enough that the ranking outcome is meaningful.
    fun realistic() = lexicon(
        "you\t有\t985",
        "yige\t一個\t889",
        "youyu\t由於\t852",
        "ge\t個\t1000",
        "yi\t一\t900",
        "yu\t於\t800",
    )

    test("recovers 有一個 from the mistyped youyuge, which no whole-code correction can reach") {
        val slipped = realistic().suggestSegmentedWithKeySlips("youyuge", maxCount = 8)

        slipped.map(PinyinEntry::text) shouldContain "有一個"
    }

    test("the recovered reading is reported under the typed code so it competes on score") {
        val slipped = realistic().suggestSegmentedWithKeySlips("youyuge", maxCount = 8)

        slipped.first { it.text == "有一個" }.code shouldBe "youyuge"
    }

    test("a slip parse is penalised, so it does not outrank an equally good literal reading") {
        val lex = realistic()
        val literal = lex.suggestWithTypoCorrection("youyuge", maxCount = 8).first()
        val slipped = lex.suggestSegmentedWithKeySlips("youyuge", maxCount = 8)
            .first { it.text == "有一個" }

        // 有一個 averages slightly higher than the literal reading, but one adjacent slip costs 70 — so
        // the literal reading still leads on first encounter. Picking 有一個 once lets learning (worth
        // up to +160) carry it past. The fix is reachability, not an automatic override.
        (slipped.weight < literal.weight) shouldBe true
        (literal.weight - slipped.weight < 160) shouldBe true
    }

    test("distant keys are never treated as slips") {
        // `p` is nowhere near `u`; proposing 有一個 from `youypge` would be noise, not recovery.
        val slipped = realistic().suggestSegmentedWithKeySlips("youypge", maxCount = 8)

        slipped.map(PinyinEntry::text) shouldNotContain "有一個"
    }

    test("short input is left alone") {
        realistic().suggestSegmentedWithKeySlips("you", maxCount = 8) shouldBe emptyList()
    }

    test("neighbours are the physically closest keys") {
        neighbourKeys('u') shouldContain 'i'
        neighbourKeys('a') shouldContain 's'
        neighbourKeys('u') shouldNotContain 'p'
    }
})
