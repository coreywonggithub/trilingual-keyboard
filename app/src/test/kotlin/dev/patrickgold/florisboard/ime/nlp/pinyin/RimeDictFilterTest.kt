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
 * Typing `wenxuejiang` in 國 returned a bare `w` as the second candidate.
 *
 * librime was not inventing it. The CC-CEDICT table we hand it carries 38 pure-ASCII rows — `w`→w,
 * `T`→t, `A`→a, each at weight 450 — and `table_translator` matched the leading `w` against a real
 * dictionary row, exactly as it should. Our side then stamped the result with the query's own code and
 * a synthetic weight near 880, which floated it to the top of the row.
 *
 * The cause is the table, not the engine. Rime's format is `text<TAB>code<TAB>weight`, so the first
 * field is what would be committed; a pure-Latin one is never a Chinese reading.
 */
class RimeDictFilterTest : FunSpec({
    test("a pure-Latin dictionary row is dropped") {
        NativeRimeEngine.isPureLatinDictEntry("w\tw\t450") shouldBe true
        NativeRimeEngine.isPureLatinDictEntry("T\tt\t450") shouldBe true
        NativeRimeEngine.isPureLatinDictEntry("ACG\tacg\t450") shouldBe true
    }

    test("Chinese rows are kept") {
        NativeRimeEngine.isPureLatinDictEntry("文學\twenxue\t826") shouldBe false
        NativeRimeEngine.isPureLatinDictEntry("獎\tjiang\t774") shouldBe false
        NativeRimeEngine.isPureLatinDictEntry("佢\tqu\t757") shouldBe false
    }

    test("mixed rows are kept — those are real words") {
        NativeRimeEngine.isPureLatinDictEntry("AA制\taazhi\t450") shouldBe false
        NativeRimeEngine.isPureLatinDictEntry("A菜\tacai\t450") shouldBe false
    }

    test("headers and comments have no tab and always pass through") {
        NativeRimeEngine.isPureLatinDictEntry("# Rime dictionary") shouldBe false
        NativeRimeEngine.isPureLatinDictEntry("---") shouldBe false
        NativeRimeEngine.isPureLatinDictEntry("name: trilingual_cc_cedict") shouldBe false
        NativeRimeEngine.isPureLatinDictEntry("") shouldBe false
    }
})
