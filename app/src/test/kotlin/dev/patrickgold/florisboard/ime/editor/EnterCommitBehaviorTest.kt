/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.editor

import dev.patrickgold.florisboard.ime.core.InputProfile
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/**
 * Enter has to accept composing text without also breaking the line. The Chinese profiles already did
 * that through the raw-composition rule; English fell straight through to the newline, so a single
 * press both accepted the word and broke the line, and the text could not be accepted on its own.
 */
class EnterCommitBehaviorTest : FunSpec({
    test("the Chinese profiles accept a raw composition on Enter") {
        shouldCommitRawCompositionOnEnter(InputProfile.MANDARIN, composingLength = 3) shouldBe true
        shouldCommitRawCompositionOnEnter(InputProfile.CANTONESE, composingLength = 3) shouldBe true
    }

    test("nothing is accepted when there is no composition") {
        shouldCommitRawCompositionOnEnter(InputProfile.MANDARIN, composingLength = 0) shouldBe false
        shouldCommitRawCompositionOnEnter(InputProfile.ENGLISH, composingLength = 0) shouldBe false
    }

    test("English is outside the raw-composition rule, which is the gap the general swallow fills") {
        // Documents the gap rather than the fix: English reaches the newline branch, and the accept
        // that now precedes it lives in KeyboardManager.handleEnter, gated on Enter meaning "newline".
        shouldCommitRawCompositionOnEnter(InputProfile.ENGLISH, composingLength = 4) shouldBe false
    }
})
