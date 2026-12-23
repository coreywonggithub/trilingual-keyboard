/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.text.keyboard

import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.window.ImeFormFactor
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlin.math.abs

private const val W = 1000f
private const val UNIT = W / 10f
private const val MARGIN = 4f

private fun key(code: Int, label: String, left: Float, right: Float, top: Float): TextKey {
    val type = if (code > 0) KeyType.CHARACTER else KeyType.MODIFIER
    val k = TextKey(TextKeyData(type = type, code = code, label = label))
    k.touchBounds.left = left
    k.touchBounds.top = top
    k.touchBounds.right = right
    k.touchBounds.bottom = top + 100f
    k.visibleBounds.applyFrom(k.touchBounds).deflateBy(MARGIN, MARGIN)
    return k
}

private fun letterRow(chars: String, top: Float, startUnits: Float): Array<TextKey> =
    chars.mapIndexed { i, ch ->
        val l = (startUnits + i) * UNIT
        key(ch.code, ch.toString(), l, l + UNIT, top)
    }.toTypedArray()

/**
 * A 1000-px QWERTY: q..p across the width, a..l inset half a key, shift z..m delete, and a bottom row
 * of `?123` (1.5), `,` (1), space (5), `.` (1), enter (1.5).
 */
private fun qwerty(): TextKeyboard {
    val top = letterRow("qwertyuiop", 0f, 0f)
    val home = letterRow("asdfghjkl", 100f, 0.5f)
    val bottom = arrayOf(
        key(KeyCode.SHIFT, "shift", 0f, 150f, 200f),
        *letterRow("zxcvbnm", 200f, 1.5f),
        key(KeyCode.DELETE, "delete", 850f, 1000f, 200f),
    )
    val space = arrayOf(
        key(KeyCode.VIEW_SYMBOLS, "?123", 0f, 150f, 300f),
        key(','.code, ",", 150f, 250f, 300f),
        key(KeyCode.SPACE, "space", 250f, 750f, 300f),
        key('.'.code, ".", 750f, 850f, 300f),
        key(KeyCode.ENTER, "enter", 850f, 1000f, 300f),
    )
    return TextKeyboard(
        arrangement = arrayOf(top, home, bottom, space),
        mode = KeyboardMode.CHARACTERS,
        extendedPopupMapping = null,
        extendedPopupMappingDefault = null,
    )
}

private fun TextKeyboard.byLabel(label: String): TextKey =
    keys().asSequence().first { (it.data as TextKeyData).label == label }

private fun close(a: Float, b: Float) = abs(a - b) < 0.01f

class SplitKeyboardGeometryTest : FunSpec({
    test("splits only the docked, wide, non-landscape-phone letter and symbol keyboards") {
        val wide = 780f
        SplitKeyboardGeometry.shouldSplit(true, KeyboardMode.CHARACTERS, wide, ImeFormFactor.Type.TABLET_PORTRAIT, true) shouldBe true
        // The inner screen of a foldable may be classed as a phone in portrait, depending on display density.
        SplitKeyboardGeometry.shouldSplit(true, KeyboardMode.CHARACTERS, wide, ImeFormFactor.Type.PHONE_PORTRAIT, true) shouldBe true
        SplitKeyboardGeometry.shouldSplit(true, KeyboardMode.SYMBOLS, wide, ImeFormFactor.Type.TABLET_PORTRAIT, true) shouldBe true
        // Off, phone-width (the cover screen), phone landscape (turned sideways), one-handed
        // or floating, and number pads: whole.
        SplitKeyboardGeometry.shouldSplit(false, KeyboardMode.CHARACTERS, wide, ImeFormFactor.Type.TABLET_PORTRAIT, true) shouldBe false
        SplitKeyboardGeometry.shouldSplit(true, KeyboardMode.CHARACTERS, 412f, ImeFormFactor.Type.PHONE_PORTRAIT, true) shouldBe false
        SplitKeyboardGeometry.shouldSplit(true, KeyboardMode.CHARACTERS, 915f, ImeFormFactor.Type.PHONE_LANDSCAPE, true) shouldBe false
        SplitKeyboardGeometry.shouldSplit(true, KeyboardMode.CHARACTERS, wide, ImeFormFactor.Type.TABLET_PORTRAIT, false) shouldBe false
        SplitKeyboardGeometry.shouldSplit(true, KeyboardMode.NUMERIC, wide, ImeFormFactor.Type.TABLET_PORTRAIT, true) shouldBe false
        SplitKeyboardGeometry.shouldSplit(true, KeyboardMode.PHONE, wide, ImeFormFactor.Type.TABLET_PORTRAIT, true) shouldBe false
    }

    test("halves go to the outer edges with the gap between them, g and v on the left") {
        val kb = qwerty()
        val s = SplitKeyboardGeometry.applyTo(kb, W, 30, MARGIN)
        close(s, 0.7f) shouldBe true
        // Top row: t ends the left half at 350 and y starts the right half at 650 (gap 30% of 1000);
        // their touch areas each reach 0.35 of a 70-px key into it.
        close(kb.byLabel("t").touchBounds.right, 350f + 24.5f) shouldBe true
        close(kb.byLabel("y").touchBounds.left - kb.byLabel("t").touchBounds.right, 300f - 2 * 0.35f * 70f) shouldBe true
        close(kb.byLabel("y").visibleBounds.left - kb.byLabel("t").visibleBounds.right, 300f + 2 * MARGIN) shouldBe true
        // g is centred on the middle and goes left; h starts the right half.
        (kb.byLabel("g").visibleBounds.center.x < 500f) shouldBe true
        (kb.byLabel("h").visibleBounds.center.x > 500f) shouldBe true
        close(kb.byLabel("h").visibleBounds.left - kb.byLabel("g").visibleBounds.right, 300f + 2 * MARGIN) shouldBe true
        // v likewise.
        (kb.byLabel("v").visibleBounds.center.x < 500f) shouldBe true
        (kb.byLabel("b").visibleBounds.center.x > 500f) shouldBe true
        // Outer edges stay put.
        close(kb.byLabel("q").touchBounds.left, 0f) shouldBe true
        close(kb.byLabel("p").touchBounds.right, W) shouldBe true
        close(kb.byLabel("shift").touchBounds.left, 0f) shouldBe true
        close(kb.byLabel("delete").touchBounds.right, W) shouldBe true
    }

    test("keys keep their visible margins and shrink by the scale") {
        val kb = qwerty()
        SplitKeyboardGeometry.applyTo(kb, W, 30, MARGIN)
        // A 100-px cell becomes 70 px; the key inside it keeps its 4-px margins.
        close(kb.byLabel("e").visibleBounds.width, 70f - 2 * MARGIN) shouldBe true
        close(kb.byLabel("i").visibleBounds.width, 70f - 2 * MARGIN) shouldBe true
        // Neighbours within a half are still 2 margins apart.
        close(kb.byLabel("w").visibleBounds.left - kb.byLabel("q").visibleBounds.right, 2 * MARGIN) shouldBe true
        close(kb.byLabel("o").visibleBounds.left - kb.byLabel("i").visibleBounds.right, 2 * MARGIN) shouldBe true
    }

    test("the space bar is one key across the gap") {
        val kb = qwerty()
        SplitKeyboardGeometry.applyTo(kb, W, 30, MARGIN)
        val space = kb.byLabel("space")
        close(space.touchBounds.left, 250f * 0.7f) shouldBe true
        close(space.touchBounds.right, 750f * 0.7f + 300f) shouldBe true
        // The keys beside it touch it, as before: no gap in the bottom row.
        close(kb.byLabel(",").touchBounds.right, space.touchBounds.left) shouldBe true
        close(kb.byLabel(".").touchBounds.left, space.touchBounds.right) shouldBe true
        close(kb.byLabel("enter").touchBounds.right, W) shouldBe true
    }

    test("the edge keys reach into the gap, and the middle of it types nothing") {
        val kb = qwerty()
        SplitKeyboardGeometry.applyTo(kb, W, 30, MARGIN)
        val t = kb.byLabel("t")
        val y = kb.byLabel("y")
        // Each reaches 0.35 of its 70-px width (24.5 px) past its old edge.
        close(t.touchBounds.right, 350f + 24.5f) shouldBe true
        close(y.touchBounds.left, 650f - 24.5f) shouldBe true
        kb.getKeyForPos(500f, 50f) shouldBe null
        kb.getKeyForPos(360f, 50f) shouldBe t
        kb.getKeyForPos(640f, 50f) shouldBe y
    }

    test("the narrowest gap still has a dead middle") {
        val kb = qwerty()
        SplitKeyboardGeometry.applyTo(kb, W, 10, MARGIN)
        val t = kb.byLabel("t")
        val y = kb.byLabel("y")
        // Gap 100 px, keys 90 px: each side reaches 31.5 px, 37 px stay dead.
        close(y.touchBounds.left - t.touchBounds.right, 37f) shouldBe true
        kb.getKeyForPos(500f, 50f) shouldBe null
    }

    test("a wide key beside the gap reaches at most 40% of it") {
        val row = arrayOf(key('a'.code, "a", 0f, 500f, 0f), key('b'.code, "b", 500f, 1000f, 0f))
        val kb = TextKeyboard(arrayOf(row), KeyboardMode.CHARACTERS, null, null)
        SplitKeyboardGeometry.applyTo(kb, W, 10, MARGIN)
        // 0.35 of a 450-px key would be 157 px, more than the whole 100-px gap; capped at 40 a side.
        close(row[0].touchBounds.right, 490f) shouldBe true
        close(row[1].touchBounds.left, 510f) shouldBe true
    }

    test("the gap is clamped to 10..50%") {
        SplitKeyboardGeometry.applyTo(qwerty(), W, 90, MARGIN).let { close(it, 0.5f) shouldBe true }
        SplitKeyboardGeometry.applyTo(qwerty(), W, 0, MARGIN).let { close(it, 0.9f) shouldBe true }
    }

    test("duplicated keys: t, g and v get a copy at the start of the right half") {
        val kb = qwerty()
        SplitKeyboardGeometry.applyTo(kb, W, 30, MARGIN, duplicateEdgeKeys = true)
        kb.splitDuplicates.map { (it.data as TextKeyData).label } shouldBe listOf("t", "g", "v")
        val (t2, g2, v2) = kb.splitDuplicates
        // Each sits right against the first key of its right-half row, two margins apart, same size as the
        // original, in the original's row.
        close(kb.byLabel("y").visibleBounds.left - t2.visibleBounds.right, 2 * MARGIN) shouldBe true
        close(kb.byLabel("h").visibleBounds.left - g2.visibleBounds.right, 2 * MARGIN) shouldBe true
        close(kb.byLabel("b").visibleBounds.left - v2.visibleBounds.right, 2 * MARGIN) shouldBe true
        close(t2.visibleBounds.width, kb.byLabel("t").visibleBounds.width) shouldBe true
        t2.visibleBounds.top shouldBe kb.byLabel("t").visibleBounds.top
        v2.touchBounds.bottom shouldBe kb.byLabel("v").touchBounds.bottom
        // The original keys stay on the left, and the arrangement itself is untouched.
        (kb.byLabel("t").visibleBounds.center.x < 500f) shouldBe true
        kb.arrangement[0].size shouldBe 10
        kb.keys().asSequence().count() shouldBe 10 + 9 + 9 + 5
    }

    test("duplicated keys: a tap on the copy types the copied letter, the gap's middle still nothing") {
        val kb = qwerty()
        SplitKeyboardGeometry.applyTo(kb, W, 30, MARGIN, duplicateEdgeKeys = true)
        val t2 = kb.splitDuplicates[0]
        val hit = kb.getKeyForPos(t2.visibleBounds.center.x, 50f)
        (hit === t2) shouldBe true
        (hit!!.data as TextKeyData).code shouldBe 't'.code
        // y no longer reaches left: its touch area starts where the copy's cell ends.
        close(kb.byLabel("y").touchBounds.left, t2.touchBounds.right) shouldBe true
        // The copy and t face each other across what is left of the gap; its middle is dead.
        val middle = (kb.byLabel("t").visibleBounds.right + t2.visibleBounds.left) / 2f
        kb.getKeyForPos(middle, 50f) shouldBe null
        (kb.byLabel("t").touchBounds.right < t2.touchBounds.left) shouldBe true
    }

    test("duplicated keys: none in the space row, the symbols keyboard, or with the switch off") {
        val kb = qwerty()
        SplitKeyboardGeometry.applyTo(kb, W, 30, MARGIN, duplicateEdgeKeys = false)
        kb.splitDuplicates shouldBe emptyList()
        val symbols = TextKeyboard(qwerty().arrangement, KeyboardMode.SYMBOLS, null, null)
        SplitKeyboardGeometry.applyTo(symbols, W, 30, MARGIN, duplicateEdgeKeys = true)
        symbols.splitDuplicates shouldBe emptyList()
        val withDups = qwerty()
        SplitKeyboardGeometry.applyTo(withDups, W, 30, MARGIN, duplicateEdgeKeys = true)
        withDups.splitDuplicates.size shouldBe 3
        // A fresh pass resets them rather than piling up more.
        SplitKeyboardGeometry.applyTo(withDups, W, 30, MARGIN, duplicateEdgeKeys = true)
        withDups.splitDuplicates.size shouldBe 3
    }

    test("key spread: letters keep their size, the space between them grows, the middle gap pays") {
        val before = qwerty().also { SplitKeyboardGeometry.applyTo(it, W, 30, MARGIN) }
        val kb = qwerty()
        val s = SplitKeyboardGeometry.applyTo(kb, W, 30, MARGIN, keySpreadPercent = 6)
        // A 70-px cell becomes 74.2 px; all 4.2 px go to the space between two keys.
        close(s, 0.742f) shouldBe true
        close(kb.byLabel("e").touchBounds.width, 74.2f) shouldBe true
        close(kb.byLabel("e").visibleBounds.width, before.byLabel("e").visibleBounds.width) shouldBe true
        close(kb.byLabel("i").visibleBounds.width, before.byLabel("i").visibleBounds.width) shouldBe true
        close(kb.byLabel("w").visibleBounds.left - kb.byLabel("q").visibleBounds.right, 2 * MARGIN + 4.2f) shouldBe true
        close(kb.byLabel("o").visibleBounds.left - kb.byLabel("i").visibleBounds.right, 2 * MARGIN + 4.2f) shouldBe true
        close(SplitKeyboardGeometry.extraKeyMarginH(W, 30, 6), 2.1f) shouldBe true
        // Cells still tile each half with no dead strip, and the outer edges stay put.
        close(kb.byLabel("w").touchBounds.left, kb.byLabel("q").touchBounds.right) shouldBe true
        close(kb.byLabel("q").touchBounds.left, 0f) shouldBe true
        close(kb.byLabel("p").touchBounds.right, W) shouldBe true
        close(kb.byLabel("space").touchBounds.left, kb.byLabel(",").touchBounds.right) shouldBe true
    }

    test("key spread: the copies of t, g and v are spaced and sized like the rest") {
        val kb = qwerty()
        SplitKeyboardGeometry.applyTo(kb, W, 30, MARGIN, duplicateEdgeKeys = true, keySpreadPercent = 6)
        val (t2, g2, v2) = kb.splitDuplicates
        for ((copy, first) in listOf(t2 to "y", g2 to "h", v2 to "b")) {
            close(kb.byLabel(first).visibleBounds.left - copy.visibleBounds.right, 2 * MARGIN + 4.2f) shouldBe true
            close(copy.visibleBounds.width, 62f) shouldBe true
            close(copy.touchBounds.right, kb.byLabel(first).touchBounds.left) shouldBe true
        }
        kb.getKeyForPos((kb.byLabel("t").visibleBounds.right + t2.visibleBounds.left) / 2f, 50f) shouldBe null
    }

    test("key spread: 0 changes nothing, and the middle gap never closes") {
        val a = qwerty().also { SplitKeyboardGeometry.applyTo(it, W, 30, MARGIN) }
        val b = qwerty().also { SplitKeyboardGeometry.applyTo(it, W, 30, MARGIN, keySpreadPercent = 0) }
        for (l in listOf("q", "t", "y", "space", "delete")) {
            close(a.byLabel(l).visibleBounds.left, b.byLabel(l).visibleBounds.left) shouldBe true
            close(a.byLabel(l).touchBounds.right, b.byLabel(l).touchBounds.right) shouldBe true
        }
        // The narrowest gap and the widest spread: the gap stays at 10%.
        val s = SplitKeyboardGeometry.applyTo(qwerty(), W, 10, MARGIN, keySpreadPercent = 20)
        close(s, 0.9f) shouldBe true
    }

    test("languages down the right edge: the right half makes room, the gap pays, no key gets smaller") {
        val before = qwerty().also { SplitKeyboardGeometry.applyTo(it, W, 30, MARGIN, keySpreadPercent = 6) }
        val kb = qwerty()
        val s = SplitKeyboardGeometry.applyTo(kb, W, 30, MARGIN, keySpreadPercent = 6, railWidth = 78f)
        close(s, 0.742f) shouldBe true
        // Every row but the last ends where the languages begin, so no key lies under them.
        for (row in kb.arrangement.dropLast(1)) (row.maxOf { it.touchBounds.right } <= W - 78f + 0.01f) shouldBe true
        for (label in listOf("p", "delete")) close(kb.byLabel(label).touchBounds.right, W - 78f) shouldBe true
        kb.getKeyForPos(W - 40f, 50f) shouldBe null
        kb.getKeyForPos(W - 40f, 250f) shouldBe null
        for (label in listOf("q", "t", "y", "p", "h", "b", "shift", "delete")) {
            close(kb.byLabel(label).visibleBounds.width, before.byLabel(label).visibleBounds.width) shouldBe true
        }
        // The left half does not move; the right half moves as one.
        close(kb.byLabel("t").visibleBounds.right, before.byLabel("t").visibleBounds.right) shouldBe true
        for (label in listOf("y", "p", "l", "delete")) {
            close(kb.byLabel(label).visibleBounds.left, before.byLabel(label).visibleBounds.left - 78f) shouldBe true
        }
        // Space and enter keep the full width.
        for (label in listOf("?123", ",", "space", ".", "enter")) {
            close(kb.byLabel(label).touchBounds.left, before.byLabel(label).touchBounds.left) shouldBe true
            close(kb.byLabel(label).touchBounds.right, before.byLabel(label).touchBounds.right) shouldBe true
        }
        kb.getKeyForPos(W - 40f, 350f) shouldBe kb.byLabel("enter")
    }

    test("languages down the right edge: the gap stays open at the narrowest setting") {
        val kb = qwerty()
        val s = SplitKeyboardGeometry.applyTo(kb, W, 10, MARGIN, keySpreadPercent = 20, railWidth = 78f)
        close(s, 0.822f) shouldBe true
        close(kb.byLabel("p").touchBounds.right, W - 78f) shouldBe true
        kb.getKeyForPos((kb.byLabel("t").visibleBounds.right + kb.byLabel("y").visibleBounds.left) / 2f, 50f) shouldBe null
    }

})
