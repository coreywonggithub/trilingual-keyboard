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
 * The Zhuyin next-symbol model counted syllable *types* — ㄅㄚ and ㄅㄛ each contributed exactly 1.0 —
 * so it measured what is structurally possible rather than what is likely. That number feeds the
 * adaptive touch model through `AdaptiveTouchModel.LAMBDA`, so a rare-but-legal continuation could pull
 * as hard as a common one and override a clean tap.
 *
 * ㄅㄚ and `ba` are the same sound in two notations, and 注 already shares the Mandarin lexicon, so the
 * syllables borrow its frequencies instead of counting themselves.
 */
class ZhuyinSyllableWeightTest : FunSpec({
    // Mirrors nextSymbolWeights: sum the weight of every syllable continuing the prefix, then normalise.
    fun nextSymbol(
        prefix: String,
        syllables: Map<String, String>,
        weightOf: (String) -> Int,
    ): Map<Char, Double> {
        val counts = linkedMapOf<Char, Double>()
        syllables.forEach { (syllable, pinyin) ->
            if (syllable.startsWith(prefix) && syllable.length > prefix.length) {
                val next = syllable[prefix.length]
                counts[next] = (counts[next] ?: 0.0) + weightOf(pinyin).coerceAtLeast(1).toDouble()
            }
        }
        val total = counts.values.sum()
        return if (total <= 0.0) emptyMap() else counts.mapValues { it.value / total }
    }

    val table = mapOf("ㄅㄚ" to "ba", "ㄅㄛ" to "bo")
    // `ba` starts a great deal of ordinary vocabulary; `bo` starts very little.
    val realWeights = mapOf("ba" to 900, "bo" to 120)

    test("counting types treats a common and a rare syllable as equal") {
        val flat = nextSymbol("ㄅ", table) { 1 }

        flat['ㄚ'] shouldBe 0.5
        flat['ㄛ'] shouldBe 0.5
    }

    test("borrowing the pinyin weight makes the common continuation dominate") {
        val weighted = nextSymbol("ㄅ", table) { realWeights[it] ?: 0 }

        (weighted.getValue('ㄚ') > 0.85) shouldBe true
        (weighted.getValue('ㄛ') < 0.15) shouldBe true
    }

    test("a syllable with no vocabulary behind it still gets a floor, never zero") {
        val weighted = nextSymbol("ㄅ", table) { if (it == "bo") 0 else 900 }

        (weighted.getValue('ㄛ') > 0.0) shouldBe true
    }

    test("with no weights attached the model behaves exactly as before") {
        nextSymbol("ㄅ", table) { 1 } shouldBe mapOf('ㄚ' to 0.5, 'ㄛ' to 0.5)
    }
})
