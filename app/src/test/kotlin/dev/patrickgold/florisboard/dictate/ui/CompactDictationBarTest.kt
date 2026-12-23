/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.ui

import androidx.compose.ui.unit.dp
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class CompactDictationBarTest : FunSpec({
    // Bar width minus the row toggle (40), the mic (48) and three mode badges (142).
    test("a folded phone shows the dot, the open one shows words") {
        isCompactDictationBar(350.dp - 230.dp, 1f) shouldBe true
        isCompactDictationBar(692.dp - 230.dp, 1f) shouldBe false
    }

    test("the classic recorder page has the whole width, so it keeps its words even when folded") {
        isCompactDictationBar(340.dp, 1f) shouldBe false
    }

    test("bigger system text needs more room, smaller text does not lower the limit") {
        isCompactDictationBar(230.dp, 1f) shouldBe false
        isCompactDictationBar(230.dp, 1.3f) shouldBe true
        isCompactDictationBar(195.dp, 0.85f) shouldBe true
    }
})
