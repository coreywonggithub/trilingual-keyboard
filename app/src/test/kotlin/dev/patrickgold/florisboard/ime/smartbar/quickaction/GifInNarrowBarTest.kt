/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.smartbar.quickaction

import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private fun key(data: TextKeyData) = QuickAction.InsertKey(data)
private val GIF = key(TextKeyData.IME_UI_MODE_GIF)
private val PASTE = key(TextKeyData.CLIPBOARD_PASTE)
private val REDO = key(TextKeyData.REDO)

/** The first actions of the bar as saved by v178 and before, with the GIF button 14th. */
private val V178 = listOf(
    TextKeyData.DICTATE_PROMPTS, TextKeyData.CLIPBOARD_SELECT_ALL, TextKeyData.UNDO, TextKeyData.REDO,
    TextKeyData.CLIPBOARD_CUT, TextKeyData.CLIPBOARD_COPY, TextKeyData.CLIPBOARD_PASTE, TextKeyData.SETTINGS,
    TextKeyData.TOGGLE_SPLIT_LAYOUT, TextKeyData.TOGGLE_FLOATING_WINDOW, TextKeyData.TOGGLE_RESIZE_MODE,
    TextKeyData.IME_UI_MODE_CLIPBOARD, TextKeyData.IME_UI_MODE_MEDIA, TextKeyData.IME_UI_MODE_GIF,
).map { key(it) }

private fun reload(a: QuickActionArrangement) = QuickActionArrangement.Serializer.run { deserialize(serialize(a)) }

class GifInNarrowBarTest : FunSpec({
    test("a fresh install shows the GIF button in a phone-width bar, and paste still fits") {
        val visible = QuickActionArrangement.Default.dynamicActions.take(QuickActionArrangement.NARROW_BAR_SLOTS)
        (GIF in visible) shouldBe true
        (PASTE in visible) shouldBe true
    }

    test("a bar saved before v179 gets the GIF button second; redo makes room, nothing is lost") {
        val saved = QuickActionArrangement(null, V178, emptyList())
        val loaded = reload(saved)
        loaded.dynamicActions.indexOf(GIF) shouldBe 1
        val visible = loaded.dynamicActions.take(QuickActionArrangement.NARROW_BAR_SLOTS)
        (PASTE in visible) shouldBe true
        (REDO in visible) shouldBe false
        loaded.dynamicActions.toSet().containsAll(V178) shouldBe true
        loaded.dynamicActions.size shouldBe loaded.dynamicActions.toSet().size
    }

    test("it happens once: moving or hiding the button afterwards sticks") {
        val migrated = reload(QuickActionArrangement(null, V178, emptyList()))
        val movedBack = migrated.copy(dynamicActions = migrated.dynamicActions - GIF + GIF)
        reload(movedBack).dynamicActions.last() shouldBe GIF
        val hidden = migrated.copy(
            dynamicActions = migrated.dynamicActions - GIF,
            hiddenActions = migrated.hiddenActions + GIF,
        )
        (GIF in reload(hidden).dynamicActions) shouldBe false
        (GIF in reload(hidden).hiddenActions) shouldBe true
    }

    test("a GIF button already hidden, or already near the front, stays where it was put") {
        val hidden = reload(QuickActionArrangement(null, V178 - GIF, listOf(GIF)))
        (GIF in hidden.dynamicActions) shouldBe false
        val front = reload(QuickActionArrangement(null, listOf(V178[0], V178[1], V178[2], GIF) + V178.subList(3, 13), emptyList()))
        front.dynamicActions.indexOf(GIF) shouldBe 3
        front.dynamicActions.indexOf(REDO) shouldBe 4
    }
})
