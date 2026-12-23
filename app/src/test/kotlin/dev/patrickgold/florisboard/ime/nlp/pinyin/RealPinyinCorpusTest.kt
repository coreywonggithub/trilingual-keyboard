/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.nlp.pinyin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.io.File

/**
 * Guards the real merged assets. Synthetic unit dictionaries cannot catch a generated overlay silently
 * ranking 熟肉 above 輸入 or downgrading 你 when the Cantonese layer is merged.
 */
class RealPinyinCorpusTest : FunSpec({
    val assets = sequenceOf(
        File("src/main/assets"),
        File("app/src/main/assets"),
    ).first(File::isDirectory)

    fun rime(path: String): PinyinLexicon =
        assets.resolve(path).bufferedReader().use(PinyinLexicon::parseRime)

    fun overlay(path: String): PinyinLexicon =
        assets.resolve(path).bufferedReader().use(PinyinLexicon::parse).withGeneratedOverlayCap()

    fun rankedSeed(path: String): PinyinLexicon =
        assets.resolve(path).bufferedReader().use(PinyinLexicon::parse)

    val shared = rime("ime/rime/terra_pinyin.dict.yaml")
    val modern = rime("ime/rime/cc_cedict_modern_traditional.dict.yaml")
        .withFrequencyConfidenceBonus()
    val taiwanRanked = rankedSeed("ime/trilingual/mcbopomofo_ranked_traditional.tsv")
    val mandarin = PinyinLexicon.merge(
        shared,
        modern,
        taiwanRanked,
        overlay("ime/trilingual/mandarin_pinyin.tsv"),
    )
    // The app's own assembly, so this guards what ships rather than a copy of it.
    val cantonese = PinyinLexicon.assembleCantonese(
        shared,
        modern,
        rankedSeed("ime/trilingual/cantonese_hanyu_pinyin.tsv"),
        rankedSeed("ime/trilingual/cantonese_core_characters.tsv"),
    )

    test("Mandarin common terms outrank generated homophones") {
        mandarin.suggest("shuru", 1).single().text shouldBe "輸入"
        mandarin.suggest("jianjian", 1).single().text shouldBe "漸漸"
        mandarin.suggest("zuixiao", 1).single().text shouldBe "最小"
    }

    test("Cantonese profile keeps common cross-profile words while retaining its overlay") {
        cantonese.suggest("ni", 1).single().text shouldBe "你"
        cantonese.suggest("zhongwen", 1).single().text shouldBe "中文"
        cantonese.suggest("jianjian", 12).map(PinyinEntry::text).contains("僭建") shouldBe true
    }

    test("the same letters give each language its own word (the example in the README)") {
        mandarin.suggest("ximi", 1).single().text shouldBe "洗米"
        cantonese.suggest("ximi", 1).single().text shouldBe "係咪"
        mandarin.suggest("ximi", 50).map(PinyinEntry::text).contains("係咪") shouldBe false
        cantonese.suggest("wugai", 1).single().text shouldBe "唔該"
        mandarin.suggest("wugai", 50).map(PinyinEntry::text).contains("唔該") shouldBe false
        cantonese.suggest("nixibiandu", 1).single().text shouldBe "你喺邊度"
    }
})
