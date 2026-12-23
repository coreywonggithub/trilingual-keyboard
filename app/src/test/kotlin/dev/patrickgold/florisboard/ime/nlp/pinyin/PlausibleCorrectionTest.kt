/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.nlp.pinyin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import java.io.StringReader

/**
 * Regression for a correction outranking the reading actually typed. Typing `youyige` (有一個) correctly
 * surfaced 有資格 first — that is `youzige`, one edit by count but `y`→`z` across the whole keyboard.
 *
 * Two faults compounded: implausible edits were admitted as corrections at all, and any correction
 * short-circuited segmentation — so 有一個, which exists only as the parse `you|yige`, was never
 * produced locally and the correction was left unopposed.
 */
class PlausibleCorrectionTest : FunSpec({
    fun lexicon(vararg rows: String): PinyinLexicon =
        PinyinLexicon.parse(StringReader(rows.joinToString("\n")))

    fun corpus() = lexicon(
        "youzige\t有資格\t900",   // one edit from youyige, but y->z is not a slip
        "you\t有\t985",
        "yige\t一個\t889",
        "ge\t個\t1000",
        "yi\t一\t900",
    )

    test("a cross-keyboard edit is not treated as a correction") {
        val results = corpus().suggestWithTypoCorrection("youyige", maxCount = 8)

        results.map(PinyinEntry::text) shouldNotContain "有資格"
    }

    test("the literal parse survives even when a correction exists") {
        val results = corpus().suggestWithTypoCorrection("youyige", maxCount = 8)

        results.map(PinyinEntry::text) shouldContain "有一個"
    }

    test("the literal parse outranks any correction") {
        val results = corpus().suggestWithTypoCorrection("youyige", maxCount = 8)

        results.first().text shouldBe "有一個"
    }

    test("an adjacent-key edit is still accepted as a correction") {
        // d->f are neighbours; 搭飛機 must stay reachable for the mistyped `dadeiji`.
        val lex = lexicon("dafeiji\t搭飛機\t850", "da\t打\t1000", "ji\t機\t900")

        val results = lex.suggestWithTypoCorrection("dadeiji", maxCount = 8)

        results.map(PinyinEntry::text) shouldContain "搭飛機"
    }

    test("the penalty ceiling admits slips and rejects distant keys") {
        (pinyinEditPenalty("youyige", "youuige") <= MAX_PLAUSIBLE_EDIT_PENALTY) shouldBe true
        (pinyinEditPenalty("youyige", "youzige") <= MAX_PLAUSIBLE_EDIT_PENALTY) shouldBe false
    }
})
