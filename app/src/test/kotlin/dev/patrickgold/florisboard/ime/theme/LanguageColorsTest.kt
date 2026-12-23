/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.patrickgold.florisboard.ime.core.InputProfile
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeUnique
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.shouldBe

class LanguageColorsTest : FunSpec({
    test("every language has its own accent") {
        InputProfile.entries.map { LanguageColors.of(it).accent }.shouldBeUnique()
    }

    test("white text and icons are readable on every accent") {
        for (profile in InputProfile.entries) {
            val contrast = 1.05f / (LanguageColors.of(profile).accent.luminance() + 0.05f)
            contrast shouldBeGreaterThan 4f
        }
    }

    test("English keeps its own blob") {
        val english = LanguageColors.of(InputProfile.ENGLISH)
        listOf(english.warm, english.core, english.deep) shouldBe
            listOf(Color(0xFFFFA040), Color(0xFFF23B3B), Color(0xFFD81B8C))
    }
})
