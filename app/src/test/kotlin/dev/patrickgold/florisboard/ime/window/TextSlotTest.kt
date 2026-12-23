/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.window

import dev.patrickgold.florisboard.dictate.DictateLegacyLayout
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/**
 * The GIF and emoji search bars live in the modern keyboard's Smartbar slot. Before v175, starting a search
 * from the GIF panel in the swipe or locked dictation layouts went back to the dictation UI, so the bar
 * vanished. These pin that a search always gets the modern keyboard and that nothing else changed.
 */
class TextSlotTest : FunSpec({
    test("a running search shows the modern keyboard in every legacy layout") {
        for (layout in DictateLegacyLayout.entries) {
            for (showModern in listOf(false, true)) {
                textSlotFor(layout, showModern, searchActive = true) shouldBe TextSlot.MODERN
            }
        }
    }

    test("without a search the layouts behave as before") {
        textSlotFor(DictateLegacyLayout.OFF, showModernKeyboard = false, searchActive = false) shouldBe TextSlot.MODERN
        textSlotFor(DictateLegacyLayout.OFF, showModernKeyboard = true, searchActive = false) shouldBe TextSlot.MODERN
        textSlotFor(DictateLegacyLayout.LOCKED, showModernKeyboard = false, searchActive = false) shouldBe TextSlot.LEGACY
        textSlotFor(DictateLegacyLayout.LOCKED, showModernKeyboard = true, searchActive = false) shouldBe TextSlot.LEGACY
        textSlotFor(DictateLegacyLayout.SWIPE, showModernKeyboard = false, searchActive = false) shouldBe TextSlot.LEGACY_SWIPE
        textSlotFor(DictateLegacyLayout.SWIPE, showModernKeyboard = true, searchActive = false) shouldBe TextSlot.MODERN_SWIPE_BACK
    }
})
