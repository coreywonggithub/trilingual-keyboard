/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.smartbar

import androidx.compose.ui.unit.dp
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private fun use(
    emojiSearch: Boolean = false,
    dictating: Boolean = false,
    passwords: Boolean = false,
    composing: Boolean = false,
    chinese: Boolean = false,
    typed: Boolean = false,
    hasWords: Boolean = false,
) = BarUse.of(emojiSearch, dictating, passwords, composing, chinese, typed, hasWords)

class WordBarTest : FunSpec({
    test("the words are there while a word is typed, the tools the rest of the time") {
        use() shouldBe BarUse.TOOLS
        use(composing = true, chinese = true, typed = true, hasWords = true) shouldBe BarUse.WORDS
        use(composing = true, typed = true, hasWords = true) shouldBe BarUse.WORDS
        use(chinese = true, typed = true, hasWords = true) shouldBe BarUse.TOOLS
        use(typed = true) shouldBe BarUse.TOOLS
    }

    test("Chinese waits for the choice, also when the reading was typed a while ago") {
        use(composing = true, chinese = true, typed = false, hasWords = true) shouldBe BarUse.WORDS
    }

    test("a word that was not typed just now leaves the tools: dictated text, a tap into an old word") {
        use(composing = true, typed = false, hasWords = true) shouldBe BarUse.TOOLS
        use(composing = true, typed = true, hasWords = false) shouldBe BarUse.TOOLS
    }

    test("the emoji search comes first, then dictation, then passwords, then words") {
        use(emojiSearch = true, dictating = true, passwords = true) shouldBe BarUse.EMOJI_SEARCH
        use(dictating = true, passwords = true, composing = true, chinese = true) shouldBe BarUse.DICTATION
        use(passwords = true, composing = true, typed = true, hasWords = true) shouldBe BarUse.PASSWORDS
    }

    test("the light is there whenever it is the dictation button") {
        for (wide in listOf(true, false)) {
            BarUse.TOOLS.keepsLight(wide) shouldBe true
            BarUse.DICTATION.keepsLight(wide) shouldBe true
        }
    }

    test("folded, the languages give way only while a Chinese word is being picked, and are back when it is in") {
        BarUse.WORDS.keepsLanguages(wide = false, picking = true) shouldBe false
        BarUse.WORDS.keepsLanguages(wide = false, picking = false) shouldBe true
        BarUse.TOOLS.keepsLanguages(wide = false) shouldBe true
    }

    test("open, the languages always stay") {
        for (use in BarUse.entries) for (picking in listOf(true, false)) use.keepsLanguages(true, picking) shouldBe true
    }

    test("a folded phone has room for five Chinese words of two characters beside the arrow, and three English ones") {
        val bar = ToolBarLayout.of(350.dp, wide = false, tools = 5, languages = 3)
        val word = 18.dp * 2 + 12.dp * 2
        (350.dp - ToolBarLayout.EDGE * 2 - 44.dp >= word * 5) shouldBe true
        (350.dp - bar.languages - ToolBarLayout.EDGE * 2 - 40.dp >= word * 3) shouldBe true
    }

    test("a folded phone has room for the words of a dictation once the languages give way") {
        val bar = ToolBarLayout.of(350.dp, wide = false, tools = 5, languages = 3)
        BarUse.DICTATION.keepsLanguages(false) shouldBe false
        (350.dp - bar.light - ToolBarLayout.EDGE >= 210.dp) shouldBe true
    }
})
