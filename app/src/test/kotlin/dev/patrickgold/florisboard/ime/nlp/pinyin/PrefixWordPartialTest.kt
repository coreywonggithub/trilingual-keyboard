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
 * Typing 大陸法系 as `dalufaxi`, observed 2026-09-08. At seven letters (`dalufax` — the last syllable
 * still incomplete) the row collapsed to 打, 大, 嗒, 達, 答 …: first-syllable single characters, with no
 * way to accept the 大陸 the engine had already produced two keystrokes earlier.
 *
 * Cause: the partial lane was built only from `suggestInitialCharacters`, which filters to
 * `isSingleUnicodeCharacter`. Multi-character prefix words were in neither lane whenever no complete
 * parse existed. Gboard offers 大陸 then 法系; we offered 大, then 陸, then 法.
 */
class PrefixWordPartialTest : FunSpec({
    // Mirrors the selection in PinyinLexicon.suggestPrefixWords: longest prefix first, words only.
    fun prefixWords(query: String, dict: Map<String, List<String>>, maxCount: Int = 8): List<String> {
        val out = LinkedHashMap<String, Unit>()
        for (length in minOf(query.length - 1, 8) downTo 2) {
            dict[query.substring(0, length)].orEmpty()
                .filter { it.length > 1 }
                .filterNot { text -> text.isNotEmpty() && text.all { it.code < 128 } }
                .forEach { out.putIfAbsent(it, Unit) }
            if (out.size >= maxCount) break
        }
        return out.keys.take(maxCount).toList()
    }

    val dict = mapOf(
        "da" to listOf("大", "打", "答"),          // single characters only
        "dalu" to listOf("大陸", "大路", "韃虜"),   // the words we want offered
        "dalufa" to listOf<String>(),
    )

    test("a multi-syllable prefix word is offered for an unfinishable input") {
        prefixWords("dalufax", dict) shouldBe listOf("大陸", "大路", "韃虜")
    }

    test("the longest prefix wins — 大陸 beats anything keyed on just `da`") {
        // `da` carries only single characters, so nothing from it can displace the `dalu` words.
        val withDaWords = dict + ("da" to listOf("大", "打", "答", "大大"))
        prefixWords("dalufax", withDaWords).first() shouldBe "大陸"
    }

    test("single characters are never returned by this lane") {
        prefixWords("dalufax", dict).none { it.length == 1 } shouldBe true
    }

    test("a Latin run is not a Chinese reading, same law as segmentation") {
        val withJunk = dict + ("dalu" to listOf("大陸", "ACG"))
        prefixWords("dalufax", withJunk) shouldBe listOf("大陸")
    }

    test("a query too short to have a prefix returns nothing") {
        prefixWords("d", dict) shouldBe emptyList()
        prefixWords("da", dict) shouldBe emptyList()
    }
})
