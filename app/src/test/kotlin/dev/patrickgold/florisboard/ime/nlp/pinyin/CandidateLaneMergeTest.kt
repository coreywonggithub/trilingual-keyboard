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
 * Regression for the `qu` row observed on device: `11區, 佢, 去, 區, …`. A junk phrase at weight 450 took
 * first place from 佢 at 1000, purely because multi-character candidates were emitted before the
 * character lane regardless of weight. Every single-character Cantonese word (佢, 唔, 係, 嘅) sat behind
 * whatever phrase happened to share its code.
 */
class CandidateLaneMergeTest : FunSpec({
    data class C(val text: String, val confidence: Double)

    val score = { c: C -> c.confidence }

    test("a heavier exact character outranks a junk phrase sharing its code") {
        val full = listOf(C("11區", 0.450))
        val characters = listOf(C("佢", 1.000), C("去", 0.952), C("區", 0.842))

        val merged = mergeByConfidence(full, characters, score)

        merged.map(C::text) shouldBe listOf("佢", "去", "區", "11區")
    }

    test("a genuinely strong phrase still leads its characters") {
        val full = listOf(C("中央公園", 0.980))
        val characters = listOf(C("中", 0.900), C("種", 0.700))

        mergeByConfidence(full, characters, score).map(C::text) shouldBe
            listOf("中央公園", "中", "種")
    }

    test("each list keeps its own order — the merge never re-sorts") {
        // `second` is deliberately out of weight order: a caller's ordering may encode more than weight
        // (contextual rank, exact-match float), and re-sorting is what discarded it in v141.
        val full = listOf(C("a", 0.9), C("b", 0.1))
        val characters = listOf(C("x", 0.5), C("y", 0.8))

        val merged = mergeByConfidence(full, characters, score)

        merged.filter { it.text in setOf("a", "b") }.map(C::text) shouldBe listOf("a", "b")
        merged.filter { it.text in setOf("x", "y") }.map(C::text) shouldBe listOf("x", "y")
    }

    test("ties keep the full candidate first, as before") {
        val full = listOf(C("區區", 0.8))
        val characters = listOf(C("區", 0.8))

        mergeByConfidence(full, characters, score).map(C::text) shouldBe listOf("區區", "區")
    }

    test("a finished reading outranks a prefix of a different syllable") {
        // The `chuan` row observed on device: 傳統, 創作, 創業, 創, … with the exact readings buried.
        // 創/窗 are `chuang` — a different syllable that merely starts with the same five letters.
        val merged = listOf(
            C("傳統", 0.856), C("創作", 0.849), C("創", 0.755), C("傳", 0.820), C("串", 0.734),
        )
        val exact = setOf("傳", "串")

        val ranked = exactMatchesFirst(merged) { it.text in exact }

        ranked.map(C::text) shouldBe listOf("傳", "串", "傳統", "創作", "創")
    }

    test("the weight order inside each group is untouched") {
        val merged = listOf(C("a", 0.9), C("b", 0.8), C("c", 0.7), C("d", 0.6))

        val ranked = exactMatchesFirst(merged) { it.text in setOf("b", "d") }

        ranked.map(C::text) shouldBe listOf("b", "d", "a", "c")
    }

    test("with no exact match, or nothing but exact matches, the list is unchanged") {
        val list = listOf(C("x", 0.9), C("y", 0.5))

        exactMatchesFirst(list) { false } shouldBe list
        exactMatchesFirst(list) { true } shouldBe list
    }

    test("an empty lane is returned unchanged") {
        mergeByConfidence(emptyList<C>(), listOf(C("佢", 1.0)), score).map(C::text) shouldBe listOf("佢")
        mergeByConfidence(listOf(C("佢", 1.0)), emptyList(), score).map(C::text) shouldBe listOf("佢")
    }
})
