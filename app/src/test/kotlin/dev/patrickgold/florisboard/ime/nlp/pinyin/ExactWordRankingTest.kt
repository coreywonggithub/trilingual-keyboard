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
 * Regression for the "I typed the whole word and it is still buried" bug: prefix matching means a
 * finished two-syllable word competes with longer phrases that merely begin with the same letters, and
 * the contextual re-sort ranked purely on weight — so 你係 (typed in full as `nixi`) lost to the heavier
 * 你係咪 and could only be reached by expanding the candidate grid.
 */
class ExactWordRankingTest : FunSpec({
    // 你係 is what was actually typed; the other two only share its prefix but carry heavier weights.
    val typed = PinyinEntry(code = "nixi", text = "你係", weight = 850)
    val longer = PinyinEntry(code = "niximi", text = "你係咪", weight = 1000)
    val longest = PinyinEntry(code = "niximiya", text = "你係咪呀", weight = 980)

    test("a word whose reading is exactly the input outranks heavier longer phrases") {
        val ranked = rankExactWordsFirst(listOf(longer, longest, typed), setOf("你係")) { it.weight }

        ranked.first().text shouldBe "你係"
    }

    test("longer phrases keep their own order behind the exact match") {
        val ranked = rankExactWordsFirst(listOf(longest, typed, longer), setOf("你係")) { it.weight }

        ranked.map(PinyinEntry::text) shouldBe listOf("你係", "你係咪", "你係咪呀")
    }

    test("with no exact match the previous weight-only ordering is untouched") {
        val ranked = rankExactWordsFirst(listOf(typed, longest, longer), emptySet()) { it.weight }

        ranked.map(PinyinEntry::text) shouldBe listOf("你係咪", "你係咪呀", "你係")
    }

    test("several exact matches stay ordered among themselves by score") {
        val weakerExact = PinyinEntry(code = "nixi", text = "妮西", weight = 700)

        val ranked = rankExactWordsFirst(
            listOf(longer, weakerExact, typed),
            setOf("你係", "妮西"),
        ) { it.weight }

        ranked.map(PinyinEntry::text) shouldBe listOf("你係", "妮西", "你係咪")
    }

    // The `dadeiji` case, observed on device: `d` typed instead of the adjacent `f`. The correction to
    // 搭飛機 (code `dafeiji`, weight 850) was found, then outranked by a librime candidate carrying the
    // synthetic weight of 880 that native entries are injected with.
    test("a one-edit correction outranks librime's synthetic weight") {
        val corrected = PinyinEntry(code = "dafeiji", text = "搭飛機", weight = 850)
        val librime = PinyinEntry(code = "dadeiji", text = "打飛機", weight = 880)

        val ranked = rankExactWordsFirst(
            listOf(librime, corrected),
            exactWordTexts = emptySet(),
            correctedWordTexts = setOf("搭飛機"),
        ) { it.weight }

        ranked.first().text shouldBe "搭飛機"
    }

    test("an exact match still outranks a correction, even a much heavier one") {
        val exactButWeak = PinyinEntry(code = "dadeiji", text = "大得意", weight = 600)
        val corrected = PinyinEntry(code = "dafeiji", text = "搭飛機", weight = 850)

        val ranked = rankExactWordsFirst(
            listOf(corrected, exactButWeak),
            exactWordTexts = setOf("大得意"),
            correctedWordTexts = setOf("搭飛機"),
        ) { it.weight }

        ranked.map(PinyinEntry::text) shouldBe listOf("大得意", "搭飛機")
    }

    test("corrections stay ordered among themselves by score") {
        val strong = PinyinEntry(code = "dafeiji", text = "搭飛機", weight = 850)
        val weak = PinyinEntry(code = "dapeiji", text = "搭配機", weight = 700)
        val other = PinyinEntry(code = "dadeiji", text = "打飛機", weight = 880)

        val ranked = rankExactWordsFirst(
            listOf(other, weak, strong),
            exactWordTexts = emptySet(),
            correctedWordTexts = setOf("搭飛機", "搭配機"),
        ) { it.weight }

        ranked.map(PinyinEntry::text) shouldBe listOf("搭飛機", "搭配機", "打飛機")
    }

    test("learning and context boosts still order entries inside the exact bucket") {
        val weakerExact = PinyinEntry(code = "nixi", text = "妮西", weight = 700)

        // 妮西 is the one the user keeps picking, so a learning boost must be able to lift it above 你係.
        val ranked = rankExactWordsFirst(listOf(typed, weakerExact), setOf("你係", "妮西")) { entry ->
            entry.weight + if (entry.text == "妮西") 200 else 0
        }

        ranked.map(PinyinEntry::text) shouldBe listOf("妮西", "你係")
    }
})
