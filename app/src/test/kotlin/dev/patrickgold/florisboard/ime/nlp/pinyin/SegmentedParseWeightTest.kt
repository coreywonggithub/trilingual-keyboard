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
 * `zhongyanggongyuan` returned 中央公寓按 ahead of 中央公園, observed on device 2026-09-02.
 *
 * The segmenter ranked the parses correctly — its score carries a 100,000 per-segment penalty, so a
 * two-piece parse always beats a three-piece one. The ranking was then discarded when each parse was
 * given the *average* of its segment weights: 中央(798)+公園(772) averages 785, while
 * 中央(798)+公寓(765)+按(843) averages 802. Any later weight-based sort put the nonsense first, which is
 * why the junk candidates all end in a heavy single character (按, 啊, 阿).
 */
class SegmentedParseWeightTest : FunSpec({
    // Mirrors the clamp applied when a parse becomes a PinyinEntry: weights must not increase along the
    // parse order, so the segmenter's ordering survives any downstream sort.
    fun clampToParseOrder(averages: List<Int>): List<Int> {
        var ceiling = 1000
        return averages.map { average ->
            val weight = minOf(average.coerceIn(0, 1000), ceiling).coerceAtLeast(1)
            ceiling = weight - 1
            weight
        }
    }

    test("a heavier average cannot overtake an earlier parse") {
        // 中央公園 ranked first with average 785; 中央公寓按 ranked second with a higher average of 802.
        val weights = clampToParseOrder(listOf(785, 802))

        weights[0] shouldBe 785
        (weights[1] < weights[0]) shouldBe true
    }

    test("weights stay on their natural scale so cross-source ranking is unchanged") {
        // The correct parse keeps its own average rather than being rescaled into some other band.
        clampToParseOrder(listOf(785, 802, 990)).first() shouldBe 785
    }

    test("a descending run is left alone") {
        clampToParseOrder(listOf(900, 800, 700)) shouldBe listOf(900, 800, 700)
    }

    test("weights never fall below one, however long the list") {
        val weights = clampToParseOrder(List(40) { 1000 })

        weights.all { it >= 1 } shouldBe true
        weights.zipWithNext().all { (a, b) -> b <= a } shouldBe true
    }
})
