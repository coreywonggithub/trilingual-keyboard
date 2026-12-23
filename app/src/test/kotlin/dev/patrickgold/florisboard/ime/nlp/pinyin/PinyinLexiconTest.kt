/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.nlp.pinyin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.io.StringReader

class PinyinLexiconTest : FunSpec({
    test("exact phrase beats prefix expansions") {
        val lexicon = parse(
            "ni\t你\t900",
            "nihao\t你好\t1000",
            "nimen\t你們\t950",
        )

        lexicon.suggest("ni", 8).map(PinyinEntry::text) shouldContainExactly
            listOf("你", "你好", "你們")
    }

    test("one accidental selection cannot overpower corpus frequency but repeated use can") {
        val lexicon = parse(
            "ge\t嘅\t900",
            "ge\t嗰\t800",
        )
        val accidentalLearning = mapOf("嗰" to 1)
        val establishedLearning = mapOf("嗰" to 31)

        lexicon.suggest("ge", 8) { accidentalLearning[it] ?: 0 }.map(PinyinEntry::text) shouldContainExactly
            listOf("嘅", "嗰")
        lexicon.suggest("ge", 8) { establishedLearning[it] ?: 0 }.map(PinyinEntry::text) shouldContainExactly
            listOf("嗰", "嘅")
    }

    test("Cantonese via Hanyu Pinyin regression examples") {
        val lexicon = parse(
            "nixibiandu\t你喺邊度\t1000",
            "nannan\t囡囡\t1000",
        )

        lexicon.suggest("nixibiandu", 1).single().text shouldBe "你喺邊度"
        lexicon.suggest("nannan", 1).single().text shouldBe "囡囡"
    }

    test("normalization accepts separators but stores deterministic lowercase codes") {
        normalizePinyin("Ni' Xi bian-du 123") shouldBe "nixibiandu"
    }

    test("Rime dictionaries strip tones and rank percentage weights") {
        val lexicon = PinyinLexicon.parseRime(
            StringReader(
                listOf(
                    "# Rime dictionary",
                    "---",
                    "name: test",
                    "...",
                    "中\tzhong1\t97%",
                    "重\tzhong4\t3%",
                    "中文\tzhong1 wen2",
                ).joinToString("\n"),
            ),
        )

        lexicon.suggest("zhong", 3).map(PinyinEntry::text) shouldContainExactly
            listOf("中", "重", "中文")
        lexicon.suggest("zhongwen", 1).single().text shouldBe "中文"
    }

    test("profile overlay replaces an identical shared-seed entry") {
        val shared = parse("bian	邊	500")
        val cantonese = parse("bian	邊	995", "biandu	邊度	1000")
        val merged = PinyinLexicon.merge(shared, cantonese)

        merged.suggest("bian", 2).map(PinyinEntry::text) shouldContainExactly
            listOf("邊", "邊度")
        merged.entries.single { it.code == "bian" && it.text == "邊" }.weight shouldBe 995
    }

    test("typo fallback repairs one wrong letter only after normal lookup fails") {
        val lexicon = parse(
            "zhong\t中\t900",
            "zhongwen\t中文\t1000",
            "zhongwen\t鍾雯\t200",
        )

        lexicon.suggestWithTypoCorrection("zhobgwen", 8).map(PinyinEntry::text) shouldContainExactly
            listOf("中文", "鍾雯")
        lexicon.suggestWithTypoCorrection("zhong", 8).map(PinyinEntry::text) shouldContainExactly
            listOf("中", "中文", "鍾雯")
    }

    test("typo fallback repairs adjacent transposition and limits corrected output") {
        val lexicon = parse(
            "zhongwen\t中文\t1000",
            "zhongwen\t鍾雯\t200",
            "zhongwen\t仲文\t100",
        )

        lexicon.suggestWithTypoCorrection("zhongwne", 20).map(PinyinEntry::text) shouldContainExactly
            listOf("中文", "鍾雯", "仲文")
    }

    test("typo correction is not hidden by an irrelevant prefix match") {
        val lexicon = parse(
            "zhobgwenhua\t罕見前綴\t400",
            "zhongwen\t中文\t1000",
        )

        lexicon.suggestWithTypoCorrection("zhobgwen", 8).first().text shouldBe "中文"
    }

    test("next-key prediction counts unique spellings and normalizes weights") {
        val lexicon = parse(
            "zhong\t中\t1000",
            "zhong\t鐘\t500",
            "zhen\t真\t500",
            "zhao\t找\t500",
        )

        val weights = lexicon.nextKeyWeights("zh")
        weights.keys.map(Int::toChar).toSet() shouldBe setOf('o', 'e', 'a')
        (weights.values.sum() > 0.999 && weights.values.sum() < 1.001) shouldBe true
        (weights['o'.code]!! > weights['e'.code]!!) shouldBe true
    }

    test("merged dictionaries retain the strongest duplicate instead of the last one") {
        val verified = parse("ni\t你\t999")
        val generated = parse("ni\t你\t850")

        PinyinLexicon.merge(verified, generated).suggest("ni", 1).single().weight shouldBe 999
    }

    test("frequency confidence and generated overlay calibration separate ordinary words from synthetic rows") {
        val verified = parse("shuru\t輸入\t823").withFrequencyConfidenceBonus()
        val generated = parse("shuru\t熟肉\t910", "shuru\t手入\t1000").withGeneratedOverlayCap()
        val merged = PinyinLexicon.merge(verified, generated)

        merged.suggest("shuru", 3).map(PinyinEntry::text) shouldContainExactly
            listOf("手入", "輸入", "熟肉")
    }

    test("long continuous Pinyin falls back to word segmentation") {
        val lexicon = parse(
            "shuru\t輸入\t1000",
            "zhongwen\t中文\t1000",
            "nixibiandu\t你喺邊度\t1000",
            "jinri\t今日\t1000",
        )

        lexicon.suggestWithTypoCorrection("shuruzhongwen", 8).first().text shouldBe "輸入中文"
        lexicon.suggestWithTypoCorrection("nixibiandujinri", 8).first().text shouldBe "你喺邊度今日"
    }

    test("unknown phrases expose stable first-character candidates while preserving the suffix") {
        val lexicon = parse(
            "shu\t輸\t1000",
            "shu\t書\t900",
            "ru\t入\t1000",
            "zhongwen\t中文\t1000",
        )

        val initial = lexicon.suggestInitialCharacters("shuruzhongwen", 8)
        initial.map(PinyinEntry::text) shouldContainExactly listOf("輸", "書")
        "shuruzhongwen".removePrefix(initial.first().code) shouldBe "ruzhongwen"
    }

    test("segmentation beats an irrelevant longer prefix when the exact phrase is unknown") {
        val lexicon = parse(
            "shu\t輸\t1000",
            "ru\t入\t1000",
            "shururen\t熟人\t700",
        )

        lexicon.suggestWithTypoCorrection("shuru", 8).first().text shouldBe "輸入"
    }

    test("a taught dynamic phrase is immediately available without rebuilding the base index") {
        val lexicon = parse("wei\t未\t900", "lai\t來\t900", "weilai\t未來\t1000")

        lexicon.addDynamicEntry(PinyinEntry("weilai", "蔚來", 1000))

        lexicon.suggest("weilai", 3) { if (it == "蔚來") 1 else 0 }
            .map(PinyinEntry::text) shouldContainExactly listOf("蔚來", "未來")
        lexicon.allEntries().last() shouldBe PinyinEntry("weilai", "蔚來", 1000)
    }
})

private fun parse(vararg rows: String): PinyinLexicon =
    PinyinLexicon.parse(StringReader(rows.joinToString("\n")))
