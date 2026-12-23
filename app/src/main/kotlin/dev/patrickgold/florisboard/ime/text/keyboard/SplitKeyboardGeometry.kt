/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.text.keyboard

import dev.patrickgold.florisboard.ime.keyboard.KeyData
import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.window.ImeFormFactor
import kotlin.math.min

/**
 * Split keyboard for wide screens (a foldable's inner screen, a tablet), the way Gboard does it: every
 * row is cut down the middle, the left half slides to the left edge, the right half to the right edge,
 * and a gap opens between them. The space bar stays one key and runs across the gap.
 *
 * It is a sideways remap of the bounds [TextKeyboard.layout] has already computed.
 * Every x is scaled by `s = (W - gap) / W`, and keys of the right half are then
 * moved right by `gap`:
 *
 *     left half:   x' = x * s
 *     right half:  x' = x * s + gap
 *
 * so each half keeps the rows' natural stagger, the outer edges stay at 0 and W, and the halves sit
 * exactly `gap` apart in every row. Nothing moves vertically, so the ergonomic touch bias (row bands,
 * space reaching up into b/v/n/m, the narrower shift) carries over as it is. Everything downstream works
 * in key widths (the adaptive-touch sigma, telemetry offsets, autocorrect
 * proximity), so it keeps working on the narrower keys. Visible keys keep their margins: the key's cell
 * is remapped and the margin put back, so the space between keys does not shrink with the scale.
 *
 * Key spread: the keys of each half can also be moved further apart than on a phone, to make a mis-press
 * less likely. The spread is a percentage of a key's cell and is paid for by the middle gap, which nobody
 * types on: a letter's cell grows by it and its visible margins grow by the same amount, so letters stay
 * the size they were and only the space between them widens. The touch areas grow with the cells, so it is
 * real room to miss in and not only a wider-looking gap.
 *
 * A key goes to the half its visible centre is on; a key centred exactly on the middle (`g` on the home
 * row and `v` on the bottom row of QWERTY) goes left, as Gboard does when it does not duplicate keys. A
 * space bar that straddles the middle bridges the gap (left edge mapped as left, right edge as right),
 * and so does any other key wider than two normal keys that straddles it.
 *
 * Duplicated keys (Gboard's "split layout to include duplicated keys", off by default): in the letter
 * keyboard, the letter at the inner edge of each left-half row (`t`, `g`, `v` on QWERTY) gets a copy at
 * the start of the right half, so either thumb reaches it. The copy is a real [TextKey] with the
 * original's data, so it types, highlights, pops up and logs telemetry like any key, but it lives in
 * [TextKeyboard.splitDuplicates], not in the arrangement: layout, the ergonomic bias,
 * autocorrect proximity and glide all keep seeing exactly the keys they were written for, and the
 * arrangement is never resized under a reader on another thread. Keys keep their size; the copy takes one
 * key's width out of the gap.
 *
 * Languages down the right edge: with a `railWidth`, the right half of every row but the last ends that much
 * earlier, and the language switcher stands in the room it leaves. The gap in the middle pays for it, so no key
 * gets smaller, and the last row (space, enter) keeps the full width.
 *
 * Touch: the keys facing each other across the gap reach into it by [GAP_REACH] of their own width (at
 * most [MAX_REACH_OF_GAP] of the free space between them), so a thumb that overshoots a little still
 * lands. The middle of the gap stays dead: a touch there types nothing.
 */
object SplitKeyboardGeometry {
    /** Narrower keyboards never split: two halves of a phone-width keyboard are too small to type on. */
    const val MIN_KEYBOARD_WIDTH_DP = 600f

    const val DEFAULT_GAP_PERCENT = 30
    const val MIN_GAP_PERCENT = 10
    const val MAX_GAP_PERCENT = 50

    /** Extra space between keys, as a percentage of a key's cell. See "Key spread" above. */
    const val DEFAULT_KEY_SPREAD_PERCENT = 6
    const val MIN_KEY_SPREAD_PERCENT = 0
    const val MAX_KEY_SPREAD_PERCENT = 20

    /** How far the keys either side of the gap reach into it, as a fraction of their own width. */
    const val GAP_REACH = 0.35f

    /** The reach of one side is also capped at this share of the free space, so a dead strip always remains. */
    const val MAX_REACH_OF_GAP = 0.4f

    private val SPLIT_MODES = setOf(KeyboardMode.CHARACTERS, KeyboardMode.SYMBOLS, KeyboardMode.SYMBOLS2)

    internal enum class Side { LEFT, RIGHT, BRIDGE }

    /**
     * Whether the keyboard should be drawn split. Only the docked full-width keyboard splits: one-handed
     * and floating are the other answers to a wide screen and are left alone. Phone landscape stays whole
     * (it is wide but short, and splitting it would change a large phone in landscape, unasked). Number
     * pads stay whole.
     */
    fun shouldSplit(
        enabled: Boolean,
        mode: KeyboardMode,
        keyboardWidthDp: Float,
        formFactor: ImeFormFactor.Type,
        fixedNormal: Boolean,
    ): Boolean {
        return enabled &&
            fixedNormal &&
            formFactor != ImeFormFactor.Type.PHONE_LANDSCAPE &&
            keyboardWidthDp >= MIN_KEYBOARD_WIDTH_DP &&
            mode in SPLIT_MODES
    }

    /**
     * What [keySpreadPercent] adds to the horizontal margin on each side of every key, in the pixels of
     * [keyboardWidth]. Half the spread, since two neighbouring margins make one space.
     */
    fun extraKeyMarginH(keyboardWidth: Float, gapPercent: Int, keySpreadPercent: Int): Float {
        val cell = keyboardWidth / 10f * (1f - gapPercent.coerceIn(MIN_GAP_PERCENT, MAX_GAP_PERCENT) / 100f)
        return cell * keySpreadPercent.coerceIn(MIN_KEY_SPREAD_PERCENT, MAX_KEY_SPREAD_PERCENT) / 100f / 2f
    }

    /**
     * Splits [keyboard] in place. [keyMarginH] is the horizontal margin between a key's cell and its
     * visible bounds, in the same pixels as the bounds. [keySpreadPercent] moves the keys apart as
     * described above; the middle gap never closes below [MIN_GAP_PERCENT] for it. With [duplicateEdgeKeys], the letter keyboard also
     * gets the copies described above, in [TextKeyboard.splitDuplicates] (always reset here); the caller
     * computes them with its evaluator. Returns the horizontal scale `s` applied to the keys (1 when
     * nothing was done), so the caller can size key popups to match.
     */
    fun applyTo(
        keyboard: TextKeyboard,
        keyboardWidth: Float,
        gapPercent: Int,
        keyMarginH: Float,
        duplicateEdgeKeys: Boolean = false,
        keySpreadPercent: Int = 0,
        railWidth: Float = 0f,
    ): Float {
        keyboard.splitDuplicates = emptyList()
        if (keyboardWidth <= 0f || keyboard.arrangement.isEmpty()) return 1f
        val spread = keySpreadPercent.coerceIn(MIN_KEY_SPREAD_PERCENT, MAX_KEY_SPREAD_PERCENT) / 100f
        val s = ((1f - gapPercent.coerceIn(MIN_GAP_PERCENT, MAX_GAP_PERCENT) / 100f) * (1f + spread))
            .coerceAtMost(1f - MIN_GAP_PERCENT / 100f - railWidth / keyboardWidth)
        val gap = keyboardWidth * (1f - s)
        val newMarginH = keyMarginH + extraKeyMarginH(keyboardWidth, gapPercent, keySpreadPercent)
        val mid = keyboardWidth / 2f
        val unit = keyboardWidth / 10f
        val duplicates = ArrayList<TextKey>()

        for ((rowIndex, row) in keyboard.arrangement.withIndex()) {
            val shift = if (rowIndex < keyboard.arrangement.lastIndex) gap - railWidth else gap
            fun mapLeft(x: Float) = x * s
            fun mapRight(x: Float) = x * s + shift
            val sides = row.map { sideOf(it, mid, unit) }
            for ((i, key) in row.withIndex()) {
                val side = sides[i]
                val toLeft: (Float) -> Float = if (side == Side.RIGHT) ::mapRight else ::mapLeft
                val toRight: (Float) -> Float = if (side == Side.LEFT) ::mapLeft else ::mapRight
                key.touchBounds.apply {
                    val l = toLeft(left)
                    val r = toRight(right)
                    left = l
                    right = r
                }
                key.visibleBounds.apply {
                    val l = toLeft(left - keyMarginH) + newMarginH
                    val r = toRight(right + keyMarginH) - newMarginH
                    left = l
                    right = r.coerceAtLeast(l)
                }
            }
            if (Side.BRIDGE in sides) continue
            val leftEdge = row.filterIndexed { i, _ -> sides[i] == Side.LEFT }.maxByOrNull { it.touchBounds.right }
            val rightEdge = row.filterIndexed { i, _ -> sides[i] == Side.RIGHT }.minByOrNull { it.touchBounds.left }
            if (leftEdge == null || rightEdge == null) continue
            val copy = if (duplicateEdgeKeys && keyboard.mode == KeyboardMode.CHARACTERS && isLetter(leftEdge)) {
                duplicateBeside(leftEdge, rightEdge, newMarginH).also { duplicates.add(it) }
            } else {
                null
            }
            // The keys that face each other across the gap: the copy, when there is one, faces the left half.
            val facing = copy ?: rightEdge
            val free = facing.touchBounds.left - leftEdge.touchBounds.right
            if (free <= 0f) continue
            leftEdge.touchBounds.apply { right += min(GAP_REACH * width, MAX_REACH_OF_GAP * free) }
            facing.touchBounds.apply { left -= min(GAP_REACH * width, MAX_REACH_OF_GAP * free) }
        }
        keyboard.splitDuplicates = duplicates
        return s
    }

    /** A copy of [original] placed immediately left of [rightEdge], the same size as the original. */
    private fun duplicateBeside(original: TextKey, rightEdge: TextKey, keyMarginH: Float): TextKey {
        val copy = TextKey(original.data)
        val cellRight = rightEdge.visibleBounds.left - keyMarginH
        copy.visibleBounds.apply {
            right = cellRight - keyMarginH
            left = right - original.visibleBounds.width
            top = original.visibleBounds.top
            bottom = original.visibleBounds.bottom
        }
        copy.touchBounds.apply {
            left = copy.visibleBounds.left - keyMarginH
            right = cellRight
            top = original.touchBounds.top
            bottom = original.touchBounds.bottom
        }
        // The right half's first key must not reach over its new neighbour.
        if (rightEdge.touchBounds.left < cellRight) rightEdge.touchBounds.left = cellRight
        return copy
    }

    private fun isLetter(key: TextKey): Boolean {
        val data = key.computedData.takeIf { it.code != KeyCode.UNSPECIFIED } ?: (key.data as? KeyData) ?: return false
        return data.type == KeyType.CHARACTER && data.code > KeyCode.SPACE
    }

    internal fun sideOf(key: TextKey, mid: Float, unit: Float): Side {
        val v = key.visibleBounds
        val eps = unit * 0.01f
        val straddles = v.left < mid - eps && v.right > mid + eps
        if (straddles) {
            val code = (key.data as? KeyData)?.code
            if (code == KeyCode.SPACE || code == KeyCode.CJK_SPACE || v.width > 2f * unit) return Side.BRIDGE
        }
        return if (v.center.x <= mid + eps) Side.LEFT else Side.RIGHT
    }
}
