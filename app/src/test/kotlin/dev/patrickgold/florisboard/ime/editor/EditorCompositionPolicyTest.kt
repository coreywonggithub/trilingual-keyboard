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

class EditorCompositionPolicyTest : FunSpec({
    test("Chinese conversion remains enabled in host no-suggestions fields") {
        shouldDetermineComposingRegionForProfile(true, true, InputProfile.MANDARIN) shouldBe true
        shouldDetermineComposingRegionForProfile(true, true, InputProfile.CANTONESE) shouldBe true
        shouldDetermineComposingRegionForProfile(true, true, InputProfile.ZHUYIN) shouldBe true
    }

    test("host no-suggestions still disables optional English prediction") {
        shouldDetermineComposingRegionForProfile(true, true, InputProfile.ENGLISH) shouldBe false
    }

    test("raw editors never receive composing regions") {
        InputProfile.entries.forEach { profile ->
            shouldDetermineComposingRegionForProfile(false, false, profile) shouldBe false
            shouldDetermineComposingRegionForProfile(false, true, profile) shouldBe false
        }
    }

    test("Enter commits literal Latin composition in both Chinese profiles") {
        shouldCommitRawCompositionOnEnter(InputProfile.MANDARIN, 4) shouldBe true
        shouldCommitRawCompositionOnEnter(InputProfile.CANTONESE, 4) shouldBe true
        shouldCommitRawCompositionOnEnter(InputProfile.ENGLISH, 4) shouldBe false
        shouldCommitRawCompositionOnEnter(InputProfile.ZHUYIN, 4) shouldBe false
        shouldCommitRawCompositionOnEnter(InputProfile.CANTONESE, 0) shouldBe false
    }
})
