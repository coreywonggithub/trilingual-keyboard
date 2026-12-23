/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.nlp.pinyin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import java.io.File
import java.io.StringReader

/**
 * In 粵 the colloquial character people actually pick must lead its reading, and a
 * Terra reading share must never pose as a frequency. Built from the real assets through the same
 * [PinyinLexicon.assembleCantonese] the app calls.
 */
class CantoneseCorePriorityTest : FunSpec({
    val assets = sequenceOf(File("src/main/assets"), File("app/src/main/assets")).first(File::isDirectory)
    fun tsv(path: String) = assets.resolve(path).bufferedReader().use(PinyinLexicon::parse)
    val terra = assets.resolve("ime/rime/terra_pinyin.dict.yaml").bufferedReader()
        .use { PinyinLexicon.parseRime(it, defaultWeight = 200) }
    val modern = assets.resolve("ime/rime/cc_cedict_modern_traditional.dict.yaml").bufferedReader()
        .use(PinyinLexicon::parseRime).withFrequencyConfidenceBonus()
    val overlay = tsv("ime/trilingual/cantonese_hanyu_pinyin.tsv")
    val cantonese = PinyinLexicon.assembleCantonese(
        terra, modern, overlay, tsv("ime/trilingual/cantonese_core_characters.tsv"),
    )
    val mandarin = PinyinLexicon.merge(
        terra, modern,
        tsv("ime/trilingual/mcbopomofo_ranked_traditional.tsv"),
        tsv("ime/trilingual/mandarin_pinyin.tsv").withGeneratedOverlayCap(),
    )
    fun first(lexicon: PinyinLexicon, reading: String) = lexicon.suggest(reading, 1).single().text

    test("粵 puts the Cantonese character first on its reading") {
        mapOf(
            "qu" to "佢", "di" to "睇", "zhong" to "仲", "bi" to "俾", "gan" to "咁", "jiang" to "講",
            "jin" to "緊", "ji" to "幾", "tong" to "同", "li" to "嚟", "yan" to "啱", "mie" to "咩",
            "shai" to "晒", "luo" to "落", "ga" to "㗎", "xi" to "係", "wu" to "唔", "mao" to "冇",
        ).forEach { (reading, expected) -> first(cantonese, reading) shouldBe expected }
    }

    test("粵 keeps the most used shared characters") {
        mapOf("wo" to "我", "you" to "有", "zai" to "在", "de" to "的", "zuo" to "做", "ma" to "嗎", "ni" to "你")
            .forEach { (reading, expected) -> first(cantonese, reading) shouldBe expected }
    }

    test("the guard can fail: without the core list 中 still leads zhong") {
        first(PinyinLexicon.merge(terra, modern, overlay.withGeneratedOverlayCap()), "zhong") shouldBe "中"
    }

    test("國 is not touched by the Cantonese list") {
        first(mandarin, "zhong") shouldBe "中"
        first(mandarin, "qu") shouldBe "去"
    }

    test("a single-reading rarity no longer reaches the top in either profile") {
        for (lexicon in listOf(cantonese, mandarin)) {
            lexicon.suggest("fan", 3).map(PinyinEntry::text) shouldNotContain "蕃"
            lexicon.suggest("zhao", 3).map(PinyinEntry::text) shouldNotContain "召"
            lexicon.suggest("chao", 3).map(PinyinEntry::text) shouldNotContain "嘲"
        }
    }

    test("a Rime percentage scales the unranked weight instead of becoming a frequency") {
        val parsed = PinyinLexicon.parseRime(
            StringReader("蕃\tfan2\t100%\n說\tshui4\t1%\n說\tshuo1\t99%\n"),
            defaultWeight = 200,
        )
        parsed.entries.single { it.text == "蕃" }.weight shouldBe 200
        parsed.entries.single { it.code == "shui" }.weight shouldBeLessThan
            parsed.entries.single { it.code == "shuo" }.weight
    }
})
