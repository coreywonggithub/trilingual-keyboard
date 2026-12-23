/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.nlp.pinyin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import java.io.StringReader

/**
 * Regression for the `youtoudaowei` (由頭到尾) bug: the segmenter used to reward adding segments, so it
 * fragmented valid syllables ("tou" -> "t"+"ou") and pulled in junk single-letter dictionary entries
 * (e.g. "t" -> "T"), producing garbage like "忧T毆打哦w...". The fix makes the fewest-segment parse win.
 */
class CantoneseSegmentationDiagnosticTest : FunSpec({
    fun parse(vararg rows: String): PinyinLexicon =
        PinyinLexicon.parse(StringReader(rows.joinToString("\n")))

    test("prefers the fewest-syllable parse over fragmenting into single-letter junk entries") {
        val lexicon = parse(
            // the correct four syllables
            "you\t由\t868",
            "tou\t頭\t833",
            "dao\t到\t947",
            "wei\t尾\t900",
            // higher-weight junk the old scoring fragmented into: t/w are real (T-shirt etc.) dict entries
            "t\tT\t1000",
            "w\tW\t1000",
            "ou\t毆\t1000",
            "da\t打\t1000",
            "o\t哦\t1000",
            "ei\t誒\t1000",
        )

        val best = lexicon.suggestWithTypoCorrection("youtoudaowei", 8).first().text.toString()
        best shouldBe "由頭到尾"
        best shouldNotContain "T"
        best shouldNotContain "w"
    }

    test("still segments multi-character dictionary phrases as whole words") {
        val lexicon = parse(
            "shuru\t輸入\t1000",
            "zhongwen\t中文\t1000",
            "shu\t輸\t900",
            "ru\t入\t900",
        )
        // shuru|zhongwen (2 segments) must beat shu|ru|zhongwen (3 segments).
        lexicon.suggestWithTypoCorrection("shuruzhongwen", 8).first().text shouldBe "輸入中文"
    }
})
