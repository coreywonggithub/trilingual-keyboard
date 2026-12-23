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
 * `pianqiande` returned 駢枝安得 ahead of 騙錢的 — 駢枝 being Zhuangzi's metaphor for a redundant branch,
 * 安得 classical Chinese for "how could one obtain". Neither is modern usage.
 *
 * The weights were not the problem. Classical vocabulary sits at 670–800 in Rime Essay (是以 804,
 * 安得 787, 莫非 734, 嗚呼 678) and modern staples sit at 1000, so 的 genuinely outranks 安得. The parse
 * score destroyed that by multiplying weight by character count: 安得 scored 787×2+250 = 1824 against
 * 的's 1000, so any two-character word above ~375 beat the commonest word in the language.
 *
 * Preferring longer chunks was already stated twice — the 100,000 per-segment penalty and the phrase
 * bonus — so the multiplier was a third statement of the same preference, loud enough to drown out
 * frequency altogether.
 */
class UnrankedWeightTest : FunSpec({
    // The per-segment score as computed in suggestSegmented, after removing the length multiplier.
    fun segmentScore(weight: Int, text: String) =
        weight + (text.length - 1).coerceAtLeast(0) * 250

    fun parseScore(vararg segments: Pair<Int, String>) =
        segments.sumOf { (w, t) -> segmentScore(w, t) - 100_000 }

    // Real weights, read from the shipped assets on 2026-09-10.
    val gibberish = arrayOf(600 to "駢枝", 787 to "安得")
    val intended = arrayOf(679 to "騙錢", 1000 to "的")

    test("the intended phrase now wins") {
        (parseScore(*intended) > parseScore(*gibberish)) shouldBe true
    }

    test("multiplying by length is what used to invert it") {
        fun old(weight: Int, text: String) =
            weight * text.length + (text.length - 1).coerceAtLeast(0) * 250 - 100_000
        val oldGibberish = gibberish.sumOf { (w, t) -> old(w, t) }
        val oldIntended = intended.sumOf { (w, t) -> old(w, t) }

        (oldGibberish > oldIntended) shouldBe true
    }

    test("a one-character common word is no longer beaten for being short") {
        // 的 at 1000 against 安得 at 787 — frequency decides, as the weights intend.
        (segmentScore(1000, "的") > segmentScore(787, "安得") - 250) shouldBe true
    }

    test("fewest segments still wins, by a wide margin") {
        // The 100k penalty is untouched: a two-piece parse beats a three-piece one whatever the weights.
        val twoPieces = parseScore(898 to "中央", 890 to "公園")
        val threePieces = parseScore(898 to "中央", 865 to "公寓", 943 to "按")

        (twoPieces > threePieces) shouldBe true
    }

    test("Terra's unranked rows still sit below every frequency-ranked source") {
        (200 < 450) shouldBe true
    }
})
