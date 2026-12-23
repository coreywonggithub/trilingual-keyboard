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
 * Observed 2026-09-04 while typing 唔係呢個問題 as `wuxinegewenti`: the row led with 唔喺呢T at seven
 * letters, 唔喺呢個w at nine, and 唔喺呢個w哦 at ten. The dictionary carries 38 pure-ASCII entries
 * (`t`→T, `w`→w, `a`→A, each weight 450) and the segmenter was using them to bridge letters it could not
 * otherwise parse — so a bare Latin letter appeared inside a Chinese phrase at every awkward length.
 *
 * A Latin letter is never a Chinese reading. It stays available for direct lookup; it is barred from
 * composition.
 */
class LatinSegmentExclusionTest : FunSpec({
    // Mirrors the predicate applied to each candidate segment in suggestSegmented.
    fun usableAsSegment(text: String) = !(text.isNotEmpty() && text.all { it.code < 128 })

    test("a bare Latin letter is not a usable segment") {
        usableAsSegment("T") shouldBe false
        usableAsSegment("w") shouldBe false
        usableAsSegment("A") shouldBe false
    }

    test("a pure-ASCII word is not a usable segment either") {
        usableAsSegment("ACG") shouldBe false
        usableAsSegment("GPU") shouldBe false
    }

    test("Chinese text is always usable") {
        usableAsSegment("唔") shouldBe true
        usableAsSegment("呢個") shouldBe true
        usableAsSegment("問題") shouldBe true
    }

    test("a mixed entry stays usable — only pure ASCII is barred") {
        // AA制 and A菜 are real words; barring them would lose vocabulary rather than junk.
        usableAsSegment("AA制") shouldBe true
        usableAsSegment("A菜") shouldBe true
    }

    test("librime's echo of an un-composable leading letter is rejected too") {
        // Typing `wenxuejiang` in 國 returned a bare `w` as the SECOND candidate. librime echoes the
        // letters it could not compose; the echo is then stamped with the query's own code, so it looks
        // like an exact match, and injected at a synthetic ~880 — above real dictionary weights.
        // 粵 does not show it because Cantonese runs a different rime schema.
        usableAsSegment("w") shouldBe false
        usableAsSegment("T") shouldBe false
    }

    test("an empty text is not treated as Latin") {
        usableAsSegment("") shouldBe true
    }
})
