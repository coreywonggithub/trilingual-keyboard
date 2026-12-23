/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.text.keyboard

import dev.patrickgold.florisboard.ime.keyboard.Key
import dev.patrickgold.florisboard.ime.keyboard.KeyData
import dev.patrickgold.florisboard.ime.keyboard.Keyboard
import dev.patrickgold.florisboard.ime.keyboard.KeyboardMode
import dev.patrickgold.florisboard.ime.popup.PopupMapping
import dev.patrickgold.florisboard.ime.nlp.pinyin.ZhuyinCodec
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import kotlin.math.abs

class TextKeyboard(
    val arrangement: Array<Array<TextKey>>,
    override val mode: KeyboardMode,
    val extendedPopupMapping: PopupMapping?,
    val extendedPopupMappingDefault: PopupMapping?,
) : Keyboard() {
    val rowCount: Int
        get() = arrangement.size

    val keyCount: Int
        get() = arrangement.sumOf { it.size }

    // The strongest neighbour the adaptive decoder rejected on the most recent tap, and the margin it
    // lost by. Carried out of resolveAdaptive so the telemetry record can include the alternative that
    // was discarded — otherwise the losing candidate leaves no trace anywhere.
    private var lastRunnerUpCode: Int = 0
    private var lastRunnerUpMargin: Float = Float.NaN

    // Every key weighed on the most recent tap, with its three terms broken out. The margin alone says
    // a neighbour won; this says *which term* won it, which is the difference between reading a flip
    // and reconstructing one from geometry the log never carried.
    private var lastScores: List<TypingTelemetry.KeyScore> = emptyList()

    /**
     * Copies of the letters at the inner edge of the left half (t, g, v on QWERTY), drawn at the start of
     * the right half on a split keyboard with duplicated keys. Set by [SplitKeyboardGeometry] on each
     * layout pass, replaced whole and never mutated. Deliberately not part of [arrangement] or [keys]: see
     * SplitKeyboardGeometry for why.
     */
    @Volatile
    var splitDuplicates: List<TextKey> = emptyList()

    override fun getKeyForPos(pointerX: Float, pointerY: Float): TextKey? {
        var hit: TextKey? = null
        for (key in keys()) {
            if (key.touchBounds.contains(pointerX, pointerY)) {
                hit = key
                break
            }
        }
        if (hit == null) {
            hit = splitDuplicates.firstOrNull { it.touchBounds.contains(pointerX, pointerY) }
        }
        // Adaptive model is OFF by default (pref); when it's on, nudge borderline taps using the language
        // bias. Every decision is recorded in the typing telemetry for offline tuning.
        val hitCodeForModel = (hit?.data as? KeyData)?.code
        val hasLanguageEvidence = AdaptiveTouchModel.enabled &&
            AdaptiveTouchModel.nextKeyWeights.isNotEmpty()
        val hasPersonalEvidence = hitCodeForModel?.let { PersonalTouchModel.hasBias(it) } == true
        val resolved = if (hit == null || (!hasLanguageEvidence && !hasPersonalEvidence)) {
            lastRunnerUpCode = 0
            lastRunnerUpMargin = Float.NaN
            lastScores = emptyList()
            hit
        } else {
            resolveAdaptive(hit, pointerX, pointerY)
        }
        // Slice 1 telemetry: record every letter tap (box + resolved + live LM distribution) for offline mining.
        // Cheap + no-op unless telemetry is active (non-password/incognito field with the pref on).
        if (hit != null) {
            val boxCode = (hit.data as? KeyData)?.code
            val resCode = (resolved?.data as? KeyData)?.code
            if (boxCode != null && resCode != null && boxCode in 'a'.code..'z'.code && resCode in 'a'.code..'z'.code) {
                val b = hit.touchBounds
                TypingTelemetry.tap(
                    pointerX, pointerY, boxCode, resCode,
                    b.left, b.top, b.right, b.bottom,
                    AdaptiveTouchModel.nextKeyWeights,
                    lastRunnerUpCode, lastRunnerUpMargin,
                    lastScores,
                )
            } else if (boxCode == KeyCode.SPACE || boxCode == KeyCode.CJK_SPACE) {
                // The spacebar was invisible to the log: only a..z taps were recorded, so a letter tap
                // that landed on space left no coordinate anywhere. The only trace was indirect — `m`
                // was 4x over-represented in what got retyped after deleting a stray space — which says
                // the overflow exists but cannot say how far it reaches. Recording where space presses
                // land lets the bottom-row boundary be sized from data rather than guessed.
                val b = hit.touchBounds
                TypingTelemetry.spaceTap(pointerX, pointerY, b.left, b.top, b.right, b.bottom)
            }
        }
        return resolved
    }

    /**
     * Local probabilistic decoder (Phase 2+3): score the box-hit key against its 4 immediate neighbours
     * (left/right in the row, up/down in the adjacent rows) by spatial Gaussian + a LINEAR language bonus,
     * and only flip to a neighbour that beats the box key by [AdaptiveTouchModel.FLIP_MARGIN]. Clean centre
     * taps have a huge spatial edge so they never flip; only genuinely-off taps that context strongly
     * disagrees with are corrected. Every call records its decision in the typing telemetry.
     */
    private fun resolveAdaptive(hit: TextKey, x: Float, y: Float): TextKey {
        lastScores = emptyList()
        if (mode != KeyboardMode.CHARACTERS) return hit
        val weights = AdaptiveTouchModel.nextKeyWeights
        val hitCode = (hit.data as? KeyData)?.code ?: return hit
        if (!isAdaptiveCharacter(hitCode)) return hit
        val hb = hit.touchBounds
        val sigma = hb.width * AdaptiveTouchModel.SIGMA
        val twoSigma2 = 2.0 * sigma * sigma
        fun adaptiveCode(k: TextKey): Int? =
            (k.data as? KeyData)?.code?.takeIf(::isAdaptiveCharacter)
        // Scored once, and the terms kept rather than only their sum: a decision that cannot be taken
        // apart afterwards can only be argued about.
        val trace = ArrayList<TypingTelemetry.KeyScore>(5)
        fun score(key: TextKey, code: Int): Double {
            val b = key.touchBounds
            val dx = (x - b.center.x).toDouble()
            val dy = (y - b.center.y).toDouble()
            val spatial = -(dx * dx + dy * dy) / twoSigma2
            val language = AdaptiveTouchModel.LAMBDA * (weights[code] ?: 0.0)
            val personal = PersonalTouchModel.bias(hitCode, code)
            trace.add(
                TypingTelemetry.KeyScore(
                    code = code,
                    spatial = spatial,
                    language = language,
                    personal = personal,
                    evidence = PersonalTouchModel.evidence(hitCode, code),
                ),
            )
            return spatial + language + personal
        }
        val hitScore = score(hit, hitCode)
        var best = hit
        var bestScore = hitScore
        // Track the strongest neighbour even when it LOSES. `best` only ever holds a winner, so when the
        // box key is kept the alternative is discarded without trace — and that alternative is exactly
        // what we need to see. The open question is whether the letter actually meant (the `i` in a u/i
        // slip) was sitting in second place by a hair, which would mean keeping both and deciding at the
        // word level fixes this class outright. If it usually is not the runner-up, a lattice won't help
        // and the cause is elsewhere.
        var runnerUp: TextKey? = null
        var runnerUpScore = Double.NEGATIVE_INFINITY
        for (n in adjacentKeys(hit)) {
            val c = adaptiveCode(n) ?: continue
            val s = score(n, c)
            if (s > runnerUpScore) { runnerUpScore = s; runnerUp = n }
            if (s > bestScore) { bestScore = s; best = n }
        }
        val flip = best !== hit && bestScore > hitScore + AdaptiveTouchModel.FLIP_MARGIN
        val result = if (flip) best else hit
        lastRunnerUpCode = runnerUp?.let(::adaptiveCode) ?: 0
        lastRunnerUpMargin = if (runnerUp != null) (hitScore - runnerUpScore).toFloat() else Float.NaN
        lastScores = trace
        return result
    }

    private fun isAdaptiveCharacter(code: Int): Boolean =
        code in 'a'.code..'z'.code || ZhuyinCodec.isCompositionChar(code.toChar())

    /** The box-hit key's immediate neighbours: left/right in its row, and up/down (nearest by x) in the rows above/below. */
    private fun adjacentKeys(key: TextKey): List<TextKey> {
        var r = -1
        var c = -1
        for (i in arrangement.indices) {
            val j = arrangement[i].indexOf(key)
            if (j >= 0) { r = i; c = j; break }
        }
        if (r < 0) return emptyList()
        val out = ArrayList<TextKey>(4)
        arrangement[r].getOrNull(c - 1)?.let { out.add(it) }
        arrangement[r].getOrNull(c + 1)?.let { out.add(it) }
        val cx = key.touchBounds.center.x
        for (dr in intArrayOf(-1, 1)) {
            val row = arrangement.getOrNull(r + dr) ?: continue
            var bestK: TextKey? = null
            var bestD = Float.MAX_VALUE
            for (k in row) {
                val b = k.touchBounds
                if (cx >= b.left && cx < b.right) { bestK = k; break }
                val d = abs(b.center.x - cx)
                if (d < bestD) { bestD = d; bestK = k }
            }
            bestK?.let { out.add(it) }
        }
        return out
    }

    override fun layout(
        keyboardWidth: Float,
        keyboardHeight: Float,
        desiredKey: Key,
        extendTouchBoundariesDownwards: Boolean,
    ) {
        if (arrangement.isEmpty()) return

        val desiredTouchBounds = desiredKey.touchBounds
        val desiredVisibleBounds = desiredKey.visibleBounds
        if (desiredTouchBounds.isEmpty() || desiredVisibleBounds.isEmpty()) return
        if (keyboardWidth.isNaN() || keyboardHeight.isNaN()) return
        val rowMarginH = abs(desiredTouchBounds.width - desiredVisibleBounds.width)
        val rowMarginV = (keyboardHeight - desiredTouchBounds.height * rowCount.toFloat()) / (rowCount - 1).coerceAtLeast(1).toFloat()

        for ((r, row) in rows().withIndex()) {
            val posY = (desiredTouchBounds.height + rowMarginV) * r
            val availableWidth = (keyboardWidth - rowMarginH) / desiredTouchBounds.width
            var requestedWidth = 0.0f
            var shrinkSum = 0.0f
            var growSum = 0.0f
            for (key in row) {
                requestedWidth += key.flayWidthFactor
                shrinkSum += key.flayShrink
                growSum += key.flayGrow
            }
            if (requestedWidth <= availableWidth) {
                // Requested with is smaller or equal to the available with, so we can grow
                val additionalWidth = availableWidth - requestedWidth
                var posX = rowMarginH / 2.0f
                for ((k, key) in row.withIndex()) {
                    val keyWidth = desiredTouchBounds.width * when (growSum) {
                        0.0f -> when (k) {
                            0, row.size - 1 -> key.flayWidthFactor + additionalWidth / 2.0f
                            else -> key.flayWidthFactor
                        }
                        else -> key.flayWidthFactor + additionalWidth * (key.flayGrow / growSum)
                    }
                    key.touchBounds.apply {
                        left = posX
                        top = posY
                        right = posX + keyWidth
                        bottom = posY + desiredTouchBounds.height
                    }
                    key.visibleBounds.apply {
                        left = key.touchBounds.left + abs(desiredTouchBounds.left - desiredVisibleBounds.left) + when {
                            growSum == 0.0f && k == 0 -> ((additionalWidth / 2.0f) * desiredTouchBounds.width)
                            else -> 0.0f
                        }
                        top = key.touchBounds.top + abs(desiredTouchBounds.top - desiredVisibleBounds.top)
                        right = key.touchBounds.right - abs(desiredTouchBounds.right - desiredVisibleBounds.right) - when {
                            growSum == 0.0f && k == row.size - 1 -> ((additionalWidth / 2.0f) * desiredTouchBounds.width)
                            else -> 0.0f
                        }
                        bottom = key.touchBounds.bottom - abs(desiredTouchBounds.bottom - desiredVisibleBounds.bottom)
                    }
                    posX += keyWidth
                    // After-adjust touch bounds for the row margin
                    key.touchBounds.apply {
                        if (k == 0) {
                            left = 0.0f
                        } else if (k == row.size - 1) {
                            right = keyboardWidth
                        }
                        if (extendTouchBoundariesDownwards && r + 1 == arrangement.size) {
                            bottom += height
                        }
                    }
                }
            } else {
                // Requested size too big, must shrink.
                val clippingWidth = requestedWidth - availableWidth
                var posX = rowMarginH / 2.0f
                for ((k, key) in row.withIndex()) {
                    val keyWidth = desiredTouchBounds.width * if (key.flayShrink == 0.0f) {
                        key.flayWidthFactor
                    } else {
                        key.flayWidthFactor - clippingWidth * (key.flayShrink / shrinkSum)
                    }
                    key.touchBounds.apply {
                        left = posX
                        top = posY
                        right = posX + keyWidth
                        bottom = posY + desiredTouchBounds.height
                    }
                    key.visibleBounds.apply {
                        left = key.touchBounds.left + abs(desiredTouchBounds.left - desiredVisibleBounds.left)
                        top = key.touchBounds.top + abs(desiredTouchBounds.top - desiredVisibleBounds.top)
                        right = key.touchBounds.right - abs(desiredTouchBounds.right - desiredVisibleBounds.right)
                        bottom = key.touchBounds.bottom - abs(desiredTouchBounds.bottom - desiredVisibleBounds.bottom)
                    }
                    posX += keyWidth
                    // After-adjust touch bounds for the row margin
                    key.touchBounds.apply {
                        if (k == 0) {
                            left = 0.0f
                        } else if (k == row.size - 1) {
                            right = keyboardWidth
                        }
                        if (extendTouchBoundariesDownwards && r + 1 == arrangement.size) {
                            bottom += height
                        }
                    }
                }
            }
        }
        applyErgonomicTouchBias(desiredTouchBounds.height)
    }

    /**
     * Ergonomic touch-target de-biasing for the standard 4-row alphabetic (QWERTY) layout. Narrows the home
     * row's touch band and hands those pixels to the top/bottom rows (contiguous, no dead gap); widens the
     * outer home-row keys; lets the space bar creep up into b/v/n/m; and narrows + shortens shift. Only the
     * QWERTY grid is touched — this is the proven v40 version; the layout-agnostic generalization is deferred.
     */
    private fun applyErgonomicTouchBias(rowHeight: Float) {
        val letterRows = arrangement.take(3).map { row ->
            row.mapNotNull { key ->
                (key.data as? KeyData)?.code?.takeIf { it in 'a'.code..'z'.code }
            }
        }
        if (
            mode != KeyboardMode.CHARACTERS ||
            !KeyboardGeometryPolicy.isStandardQwerty(rowCount, letterRows)
        ) {
            return
        }
        val homeRowShrinkFraction = 0.11f
        val spaceEncroachFraction = 0.24f
        val shiftShrinkFraction = 0.35f
        val shiftHeightShrinkFraction = 0.20f
        val homeEdgeBulgeFraction = 0.25f

        val shrink = rowHeight * homeRowShrinkFraction
        val topRow = arrangement[0]
        val homeRow = arrangement[1]
        val bottomRow = arrangement[2]
        val spanTop = topRow.firstOrNull()?.touchBounds?.top ?: return
        val spanBottom = bottomRow.firstOrNull()?.touchBounds?.bottom ?: return

        val newHomeTop = spanTop + rowHeight + shrink
        val newHomeBottom = newHomeTop + (rowHeight - 2f * shrink)
        for (key in topRow) key.touchBounds.apply { top = spanTop; bottom = newHomeTop }
        for (key in homeRow) key.touchBounds.apply { top = newHomeTop; bottom = newHomeBottom }
        for (key in bottomRow) key.touchBounds.apply { top = newHomeBottom; bottom = spanBottom }

        val n = homeRow.size
        if (n >= 5) {
            val left = homeRow.first().touchBounds.left
            val totalWidth = homeRow.last().touchBounds.right - left
            if (totalWidth > 0f) {
                val center = (n - 1) / 2.0
                val factors = DoubleArray(n) { i -> 1.0 + homeEdgeBulgeFraction * (abs(i - center) / center) }
                val factorSum = factors.sum()
                var x = left
                for (i in homeRow.indices) {
                    val w = (totalWidth * (factors[i] / factorSum)).toFloat()
                    homeRow[i].touchBounds.left = x
                    homeRow[i].touchBounds.right = x + w
                    x += w
                }
                homeRow.last().touchBounds.right = left + totalWidth
            }
        }

        val spaceKey = keys().asSequence().firstOrNull { (it.data as? KeyData)?.code == KeyCode.SPACE } ?: return
        val newSpaceTop = spanBottom - rowHeight * spaceEncroachFraction
        if (newSpaceTop < spaceKey.touchBounds.top) {
            spaceKey.touchBounds.top = newSpaceTop
            for (key in bottomRow) {
                val code = (key.data as? KeyData)?.code ?: continue
                if (code != 'b'.code && code != 'v'.code && code != 'n'.code && code != 'm'.code) continue
                val kb = key.touchBounds
                val overlapsHorizontally = kb.right > spaceKey.touchBounds.left && kb.left < spaceKey.touchBounds.right
                if (overlapsHorizontally && kb.bottom > newSpaceTop) kb.bottom = newSpaceTop
            }
        }

        val shiftIdx = bottomRow.indexOfFirst { (it.data as? KeyData)?.code == KeyCode.SHIFT }
        if (shiftIdx >= 0) {
            val shift = bottomRow[shiftIdx].touchBounds
            shift.right = shift.left + shift.width * (1f - shiftShrinkFraction)
            val newShiftTop = shift.top + rowHeight * shiftHeightShrinkFraction
            for (key in homeRow) {
                val hb = key.touchBounds
                if (hb.right > shift.left && hb.left < shift.right && hb.bottom < newShiftTop) hb.bottom = newShiftTop
            }
            shift.top = newShiftTop
        }
    }

    override fun keys(): Iterator<TextKey> {
        return TextKeyboardIterator(arrangement)
    }

    fun rows(): Iterator<Array<TextKey>> {
        return arrangement.iterator()
    }

    class TextKeyboardIterator internal constructor(
        private val arrangement: Array<Array<TextKey>>
    ) : Iterator<TextKey> {
        private var rowIndex: Int = 0
        private var keyIndex: Int = 0

        override fun hasNext(): Boolean {
            return rowIndex < arrangement.size && keyIndex < arrangement[rowIndex].size
        }

        override fun next(): TextKey {
            val next = arrangement[rowIndex][keyIndex]
            if (keyIndex + 1 == arrangement[rowIndex].size) {
                rowIndex++
                keyIndex = 0
            } else {
                keyIndex++
            }
            return next
        }
    }
}
