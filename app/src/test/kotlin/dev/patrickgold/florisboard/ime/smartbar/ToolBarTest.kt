/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.smartbar

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.dictate.DictatePromptsLayout
import dev.patrickgold.florisboard.dictate.provider.ModelJob
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickAction
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionArrangement
import dev.patrickgold.florisboard.ime.smartbar.quickaction.keyData
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private fun end(width: Dp, wide: Boolean, languages: Int): Dp {
    val tools = BarTool.forWidth(wide).size
    val layout = ToolBarLayout.of(width, wide, tools, languages)
    return layout.light + layout.tool * tools + layout.languages + ToolBarLayout.EDGE
}

class ToolBarTest : FunSpec({
    test("the tools and their order; folded there is no copy") {
        BarTool.forWidth(wide = false) shouldBe listOf(BarTool.GIF, BarTool.EMOJI, BarTool.PASTE, BarTool.SETTINGS, BarTool.MORE)
        BarTool.forWidth(wide = true) shouldBe listOf(
            BarTool.GIF, BarTool.EMOJI, BarTool.COPY, BarTool.PASTE, BarTool.SETTINGS,
            BarTool.VOICE_MODEL, BarTool.REWORDING_MODEL, BarTool.UNDO, BarTool.REDO, BarTool.CUT, BarTool.SELECT_ALL,
            BarTool.MORE,
        )
        BarTool.entries.filter { it.models != null }.map { it.models } shouldBe ModelJob.entries
        BarTool.entries.all { (it.key == null) == (it.models != null) } shouldBe true
    }

    test("nothing ever runs off the bar, at any width and with any number of languages") {
        for (languages in 0..4) {
            for (width in 280..599) (end(width.dp, false, languages) <= width.dp + 0.01.dp) shouldBe true
            for (width in 600..1000) (end(width.dp, true, languages) <= width.dp + 0.01.dp) shouldBe true
        }
    }

    test("on a foldable every button is wide enough for a thumb") {
        // Folded: four tools, the dots and three languages.
        val folded = ToolBarLayout.of(350.dp, wide = false, tools = 5, languages = 3)
        (folded.tool >= 35.dp) shouldBe true
        (folded.languages / 3 >= 38.dp) shouldBe true
        // Open, languages down the right edge.
        ToolBarLayout.of(642.dp, wide = true, tools = 12, languages = 0).tool.let { it >= 48.dp } shouldBe true
        // Open with a number pad: they come back into the bar.
        val pad = ToolBarLayout.of(692.dp, wide = true, tools = 12, languages = 3)
        (pad.tool >= 39.dp) shouldBe true
        (pad.languages / 3 >= 50.dp) shouldBe true
    }

    test("one language needs no switcher") {
        ToolBarLayout.of(350.dp, wide = false, tools = 4, languages = 1).languages shouldBe 0.dp
    }

    test("a model list knows where its icon is") {
        val layout = ToolBarLayout.of(692.dp, wide = true, tools = 11, languages = 0)
        layout.toolCenter(0) shouldBe 56.dp + 26.dp
        layout.toolCenter(5) shouldBe 56.dp + 52.dp * 5 + 26.dp
    }

    test("the dots have every other tool, the wand included, and none twice") {
        val arrangement = QuickActionArrangement.Default
        for (wide in listOf(false, true)) {
            val bar = BarTool.forWidth(wide)
            val behind = toolsBehindTheDots(arrangement, DictatePromptsLayout.PANEL, bar).map { it.keyData().code }
            (KeyCode.DICTATE_PROMPTS in behind) shouldBe true
            behind.any { code -> bar.any { it.key?.code == code } } shouldBe false
            (KeyCode.IME_UI_MODE_DICTATE in behind) shouldBe false
            behind.size shouldBe behind.toSet().size
            // Folded, copy and the rest of the open bar are still one tap away.
            val everywhere = behind.toSet() + bar.mapNotNull { it.key?.code } + KeyCode.IME_UI_MODE_DICTATE
            arrangement.dynamicActions.map { it.keyData().code }.filter { it !in everywhere } shouldBe emptyList()
        }
    }

    test("a tool the user has hidden stays hidden, and a custom sticky button is not lost") {
        val history = QuickAction.InsertKey(TextKeyData.IME_UI_MODE_CLIPBOARD)
        val cut = QuickAction.InsertKey(TextKeyData.CLIPBOARD_CUT)
        val arrangement = QuickActionArrangement(stickyAction = history, dynamicActions = emptyList(), hiddenActions = listOf(cut))
        toolsBehindTheDots(arrangement, DictatePromptsLayout.PANEL, BarTool.forWidth(false)) shouldBe listOf(history)
    }

    test("every icon can be drawn") {
        ToolIcons.all().size shouldBe 15
        ToolIcons.all().map { it.name }.toSet().size shouldBe 15
        ToolIcons.all().all { it.viewportWidth == 24f && it.root.size > 0 } shouldBe true
    }
})
