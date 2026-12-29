/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.nlp.pinyin

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import java.io.File
import java.io.StringReader

/**
 * Rare characters are typed by how they look (甴 like 由, `you`) or by how they sound in Cantonese (踎 `mao`),
 * because few people know their Mandarin reading. Built from the real assets, so it guards what ships.
 */
class CantoneseEverydayWordsTest : FunSpec({
    val assets = sequenceOf(File("src/main/assets"), File("app/src/main/assets")).first(File::isDirectory)
    fun tsv(path: String) = assets.resolve(path).bufferedReader().use(PinyinLexicon::parse)
    val terra = assets.resolve("ime/rime/terra_pinyin.dict.yaml").bufferedReader()
        .use { PinyinLexicon.parseRime(it, defaultWeight = 200) }
    val modern = assets.resolve("ime/rime/cc_cedict_modern_traditional.dict.yaml").bufferedReader()
        .use(PinyinLexicon::parseRime).withFrequencyConfidenceBonus()
    val overlay = tsv("ime/trilingual/cantonese_hanyu_pinyin.tsv")
    val core = tsv("ime/trilingual/cantonese_core_characters.tsv")
    val cantonese = PinyinLexicon.assembleCantonese(terra, modern, overlay, core)
    fun row(reading: String, count: Int) = cantonese.suggest(reading, count).filter { it.code == reading }.map(PinyinEntry::text)

    test("曱甴 is found however it is spelled, and 加油 keeps jiayou") {
        for (reading in listOf("yueyou", "yayou", "yuezha")) row(reading, 3) shouldContain "曱甴"
        row("jiayou", 1) shouldBe listOf("加油")
        row("jiayou", 6) shouldContain "曱甴"
    }

    test("the Cantonese sound works too") {
        mapOf("maodi" to "踎低", "angzai" to "奀仔", "gazha" to "曱甴", "xirong" to "細蓉", "maienji" to "麥奀記")
            .forEach { (reading, word) -> withClue(reading) { row(reading, 1) shouldBe listOf(word) } }
        mapOf("maiangji" to "麥奀記", "moudi" to "踎低", "enzai" to "奀仔", "fanjiao" to "瞓覺", "nanzhu" to "諗住", "darong" to "大蓉")
            .filterNot { (reading, word) -> word in row(reading, 5) }.toList().shouldBeEmpty()
    }

    test("諗 comes up however it is tried: by its sound, by 念, or by its Mandarin reading") {
        for (reading in listOf("nam", "lam", "shen")) withClue(reading) { row(reading, 1) shouldBe listOf("諗") }
        row("nian", 2) shouldContain "諗"
        row("nan", 4) shouldContain "諗"
        row("lan", 4) shouldContain "諗"
        row("nian", 1) shouldBe listOf("年")
        mapOf("namzhu" to "諗住", "lamye" to "諗嘢", "namxia" to "諗下", "lamdao" to "諗到", "nianzhu" to "諗住", "shenzhu" to "諗住")
            .filterNot { (reading, word) -> word in row(reading, 3) }.toList().shouldBeEmpty()
    }

    test("nam and lam do not break up ordinary words") {
        for (typed in listOf("lamian", "nameduo", "namehao", "lamajiao", "lamianguan", "namenani", "namanfan", "lamenkou")) {
            withClue(typed) {
                cantonese.suggestWithTypoCorrection(typed, 3).map(PinyinEntry::text).filter { "諗" in it || "冧" in it || "腍" in it }
                    .shouldBeEmpty()
            }
        }
    }

    test("甴 is near the front of you") {
        row("you", 10) shouldContain "甴"
        row("you", 2) shouldBe listOf("有", "又")
    }

    test("everyday words that were missing are there") {
        mapOf(
            "moudi" to "踎低", "kanbei" to "冚被", "mieshubao" to "孭書包", "niaobao" to "嬲爆", "enzai" to "奀仔",
            "quezai" to "雀仔", "mazai" to "孖仔", "wuhui" to "唔會", "didao" to "睇到", "xidu" to "喺度",
            "hongbao" to "紅包", "shuaizai" to "衰仔", "xiaqin" to "嚇親",
        ).filterNot { (reading, word) -> word in row(reading, 5) }.toList().shouldBeEmpty()
    }

    test("the word list itself is reachable: every word leads or is within the first page of its spelling") {
        val generated = assets.resolve("ime/trilingual/cantonese_hanyu_pinyin.tsv").readLines()
            .dropWhile { !it.startsWith("# --- everyday words") }.drop(1).map { it.split('\t') }
        withClue("rows under the marker") { (generated.size > 7_000) shouldBe true }
        generated.filter { it[1].codePointCount(0, it[1].length) == 1 }
            .filterNot { (code, text) -> text in row(code, 30) }.shouldBeEmpty()
        generated.filter { it[1].codePointCount(0, it[1].length) > 1 }
            .filterNot { (code, text) -> text in row(code, 30) }.shouldBeEmpty()
    }

    test("a misspelled row no longer beats a real word") {
        row("dade", 1) shouldBe listOf("打得")
        row("shitou", 3) shouldContain "石頭"
        row("mianbao", 1) shouldBe listOf("麵包")
        row("mishu", 1) shouldBe listOf("秘書")
        row("feifa", 1) shouldBe listOf("非法")
    }

    test("the guard can fail: without the everyday rows yueyou finds nothing") {
        val old = assets.resolve("ime/trilingual/cantonese_hanyu_pinyin.tsv").readLines()
            .takeWhile { !it.startsWith("# --- everyday words") }.joinToString("\n")
        val before = PinyinLexicon.assembleCantonese(terra, modern, PinyinLexicon.parse(StringReader(old)), core)
        before.suggest("yueyou", 5).map(PinyinEntry::text) shouldNotContain "曱甴"
        before.suggest("you", 60).map(PinyinEntry::text) shouldNotContain "甴"
        before.suggest("yuezha", 5).map(PinyinEntry::text) shouldContain "曱甴"
    }
})
