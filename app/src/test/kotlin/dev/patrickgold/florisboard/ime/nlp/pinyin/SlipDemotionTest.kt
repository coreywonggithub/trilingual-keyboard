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
 * `wenxuejiang` returned 哦恩學講 ahead of 文學獎, observed on device 2026-09-03.
 *
 * 哦 is keyed `e`, and `w`→`e` is an adjacent-key slip, so that candidate is a slip variant — not a
 * literal reading. The lexicon returns literal parses first and says so, but the weight clamp that keeps
 * an ordering intact runs PER CALL, and every slip variant is its own call: each restarts from a ceiling
 * of 1000 and can be handed a higher weight than the literal parse, which the ranking then floats.
 */
class SlipDemotionTest : FunSpec({
    // Mirrors the cascade applied where the three sources are concatenated.
    fun cascade(literal: List<Int>, slips: List<Int>, corrections: List<Int>): Pair<List<Int>, List<Int>> {
        val literalFloor = literal.minOrNull() ?: 1000
        val demotedSlips = slips.map { minOf(it, literalFloor - 1).coerceAtLeast(1) }
        val slipFloor = demotedSlips.minOrNull() ?: literalFloor
        val demotedCorrections = corrections.map { minOf(it, slipFloor - 1).coerceAtLeast(1) }
        return demotedSlips to demotedCorrections
    }

    test("a slip can never outweigh the weakest literal parse") {
        // 文學(826)+獎(774) averages 800; the slip variant restarted at a ceiling of 1000.
        val (slips, _) = cascade(literal = listOf(800), slips = listOf(1000, 950), corrections = emptyList())

        slips.all { it < 800 } shouldBe true
    }

    test("a whole-code correction ranks below every slip") {
        val (slips, corrections) = cascade(listOf(800), listOf(1000), listOf(1000))

        (corrections.max() < slips.min()) shouldBe true
    }

    test("slips that were already weaker are left alone") {
        val (slips, _) = cascade(listOf(800), listOf(500, 400), emptyList())

        slips shouldBe listOf(500, 400)
    }

    test("nothing is dropped or driven below one") {
        val (slips, corrections) = cascade(listOf(2), listOf(900, 900), listOf(900))

        slips.size shouldBe 2
        corrections.size shouldBe 1
        (slips + corrections).all { it >= 1 } shouldBe true
    }

    test("with no literal parse the slips keep their own ordering") {
        val (slips, _) = cascade(emptyList(), listOf(900, 700), emptyList())

        slips shouldBe listOf(900, 700)
    }
})
