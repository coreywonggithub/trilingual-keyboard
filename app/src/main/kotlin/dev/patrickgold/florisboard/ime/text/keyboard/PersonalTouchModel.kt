/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.text.keyboard

import android.content.Context
import dev.patrickgold.florisboard.ime.nlp.pinyin.ZhuyinCodec
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ln

/**
 * On-device confusion model learned from high-confidence "tap, backspace, replacement tap" edits.
 *
 * It stores only aggregate key-pair counts (for example b→n = 7), never the word or application text.
 * The learned bonus is deliberately bounded and still competes with the geometric likelihood in
 * [TextKeyboard], so two accidental edits cannot permanently remap a key.
 */
object PersonalTouchModel {
    private const val PREFS = "trilingual_personal_touch_v1"
    private const val PREFIX = "confusion:"

    /** Marks that the pre-v141 confusion counts have been cleared — see [purgeCorruptedHistory]. */
    private const val KEY_PURGED_PRE_V141 = "purged_pre_v141"

    /** Marks that the self-taught symmetric counts have been cleared — see [purgeSelfTaughtHistory]. */
    private const val KEY_PURGED_SYMMETRIC = "purged_symmetric_v146"
    private const val MAX_COUNT = 2_000
    private const val MIN_EVIDENCE = 2
    private const val MAX_BONUS = 0.95

    private val counts = ConcurrentHashMap<Long, Int>()
    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext != null) return
        synchronized(this) {
            if (appContext != null) return
            val applicationContext = context.applicationContext
            val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            purgeCorruptedHistory(prefs)
            purgeSelfTaughtHistory(prefs)
            prefs.all.forEach { (key, value) ->
                if (!key.startsWith(PREFIX) || value !is Int || value <= 0) return@forEach
                decodeKey(key.removePrefix(PREFIX))?.let { counts[it] = value.coerceAtMost(MAX_COUNT) }
            }
            appContext = applicationContext
        }
    }

    /**
     * One-time wipe of confusion counts learned before 2026-08-17.
     *
     * This model learns from backspace-then-retype: a different key resolved shortly after a previous
     * one is recorded as "he meant the second". That inference is only valid when the retype was caused
     * by a MIS-TAP. Until v141 several ranking defects forced constant retyping for reasons that had
     * nothing to do with where the finger landed — 有一個 was unreachable for `youyige`, 搭飛機 sat six
     * backspaces deep for `dadeiji`, and tapping a character mid-phrase destroyed the rest of the input.
     * Every one of those workarounds was recorded here as a key confusion.
     *
     * The result was a feedback loop: bad ranking caused retyping, retyping taught false confusions, and
     * those confusions then overrode correct taps — on-device logs show clean `i` box-hits being flipped
     * to `u` with zero language evidence, plus the same for a/s, o/p and w/q. The learned data is not
     * merely stale, it is wrong, and it cannot be told apart from genuine evidence after the fact.
     *
     * Now that the ranking defects are fixed, retyping means what the model always assumed it meant, so
     * the honest move is to start over rather than keep counts taught by bugs.
     */
    private fun purgeCorruptedHistory(prefs: android.content.SharedPreferences) {
        if (prefs.getBoolean(KEY_PURGED_PRE_V141, false)) return
        prefs.edit().apply {
            prefs.all.keys.filter { it.startsWith(PREFIX) }.forEach(::remove)
            putBoolean(KEY_PURGED_PRE_V141, true)
        }.apply()
        counts.clear()
    }

    /**
     * Records a backspace-then-retype. [boxKey] is the key the finger actually landed on, which differs
     * from [observed] exactly when the adaptive model flipped that tap.
     */
    /**
     * One-time wipe of the counts grown between 2026-08-17 and 2026-08-25.
     *
     * Those were learned honestly — no ranking defect was feeding them this time — but by a rule that
     * treated the undo of the model's own flip as a fresh confusion, so the model taught itself the
     * mirror of every bias it acted on. The counts are the loop's output, not the finger's, and with the
     * rule corrected they would still take days to unwind on their own. Same reasoning as
     * [purgeCorruptedHistory]: start from honest data rather than defend the numbers already there.
     */
    private fun purgeSelfTaughtHistory(prefs: android.content.SharedPreferences) {
        if (prefs.getBoolean(KEY_PURGED_SYMMETRIC, false)) return
        prefs.edit().apply {
            prefs.all.keys.filter { it.startsWith(PREFIX) }.forEach(::remove)
            putBoolean(KEY_PURGED_SYMMETRIC, true)
        }.apply()
        counts.clear()
    }

    /**
     * Records a backspace-then-retype. [boxKey] is the key the finger actually landed on, and [dx]/[dy]
     * are where inside that key it landed, in key widths/heights from the centre. Pass `NaN` when the
     * position is unknown.
     */
    fun recordCorrection(
        observed: Int,
        expected: Int,
        boxKey: Int = observed,
        dx: Float = Float.NaN,
        dy: Float = Float.NaN,
    ) {
        val context = appContext ?: return
        val (key, value) = applyCorrection(observed, expected, boxKey, dx, dy) ?: return
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (value <= 0) editor.remove("$PREFIX${encodeKey(key)}") else editor.putInt("$PREFIX${encodeKey(key)}", value)
        editor.apply()
    }

    /**
     * The in-memory half of [recordCorrection], returning the pair and its new count, or null when
     * nothing was learned. Separated so the learning rules are testable without a Context.
     */
    internal fun applyCorrection(
        observed: Int,
        expected: Int,
        boxKey: Int = observed,
        dx: Float = Float.NaN,
        dy: Float = Float.NaN,
    ): Pair<Long, Int>? {
        if (observed == expected) return null
        // The model flipped this tap and the user has just put it back. The lesson is that the flip was
        // wrong — NOT that `observed` should become `expected`. Recording the mirror is what makes a pair
        // symmetric, and a symmetric pair flips forever: measured 2026-08-25, five days after a clean
        // purge, personal-driven flips had tripled to 19.9 per 1,000 taps across seven self-taught pairs,
        // with `r`/`t` evidence in both directions. The model was learning from its own output.
        if (boxKey != observed && expected == boxKey) {
            val key = pairKey(boxKey, observed)
            val current = counts[key] ?: return null
            val next = (current - 1).coerceAtLeast(0)
            if (next == 0) counts.remove(key) else counts[key] = next
            return key to next
        }
        if (!arePhysicalNeighbours(observed, expected)) return null
        // Adjacency in the layout is not evidence of a slip. Measured 2026-08-25: 7 of 20 learned
        // corrections came from taps that landed dead centre or on the FAR side from the key retyped —
        // `s`→`a` from a tap 0.27 key-widths to the *right* of `s`, `m`→`n` from a tap 0.002 off centre.
        // Those are ordinary edits that happen to swap in an adjacent letter, and learning "he meant `a`"
        // from a tap moving away from `a` is indefensible at any threshold. So the gate is sign-only:
        // the finger must at least have been on the correct side. No constant to tune.
        if (!landedToward(boxKey, expected, dx, dy)) return null
        val key = pairKey(observed, expected)
        val next = ((counts[key] ?: 0) + 1).coerceAtMost(MAX_COUNT)
        counts[key] = next
        return key to next
    }

    /**
     * Corrections one way minus corrections the other.
     *
     * A pair with evidence in both directions carries no information about which key was meant: at
     * `MIN_EVIDENCE` the raw count produces ≈0.78 each way, which buries a spatial term of −0.4 that is
     * arguing against the flip, so whichever key the finger hits gets flipped to the other one. Netting
     * makes that cancel, leaving the spatial term to decide, while a genuine one-way bias survives intact.
     */
    /**
     * Whether a tap inside [boxKey] was moving toward [target].
     *
     * Unknown position (`NaN`) allows the correction through: the gate exists to reject positive
     * evidence to the contrary, not to demand evidence a caller may not have.
     *
     * On a diagonal neighbour both axes must agree — a genuine diagonal slip lands toward the corner,
     * and requiring only one axis would readmit the centred taps this is meant to exclude.
     */
    internal fun landedToward(boxKey: Int, target: Int, dx: Float, dy: Float): Boolean {
        val from = gridPosition(boxKey) ?: return true
        val to = gridPosition(target) ?: return true
        val columnDelta = to.second - from.second
        val rowDelta = to.first - from.first
        if (columnDelta != 0 && !dx.isNaN() && dx * columnDelta <= 0f) return false
        // Row index and screen y both increase downward, so the signs compare directly.
        if (rowDelta != 0 && !dy.isNaN() && dy * rowDelta <= 0f) return false
        return true
    }

    /** Row and column of a key on the physical QWERTY grid, or null for anything not on it. */
    private fun gridPosition(code: Int): Pair<Int, Int>? {
        val key = physicalKey(code) ?: return null
        KEY_ROWS.forEachIndexed { row, keys ->
            val column = keys.indexOf(key)
            if (column >= 0) return row to column
        }
        return null
    }

    internal fun netEvidence(observed: Int, candidate: Int): Int =
        (counts[pairKey(observed, candidate)] ?: 0) - (counts[pairKey(candidate, observed)] ?: 0)

    /**
     * Whether the learned bias is allowed to influence a tap. Set from the pref.
     *
     * Default off: left to run, the model rebuilds a bias from ordinary corrections within days and then flips
     * taps that were fine. It keeps learning either way, so it can be switched on in the settings store.
     */
    @Volatile var biasEnabled: Boolean = false

    /** Additive log-score bonus for resolving an [observed] box hit as [candidate]. */
    fun bias(observed: Int, candidate: Int): Double {
        if (!biasEnabled) return 0.0
        if (observed == candidate) return 0.0
        val evidence = netEvidence(observed, candidate)
        if (evidence < MIN_EVIDENCE) return 0.0
        val total = counts.keys
            .filter { (it shr 32).toInt() == observed }
            .sumOf { netEvidence(observed, it.toInt()).coerceAtLeast(0) }
            .coerceAtLeast(evidence)
        val confidence = evidence.toDouble() / total.toDouble()
        return (0.23 * (ln(evidence + 1.0) / ln(2.0)) + 0.42 * confidence).coerceAtMost(MAX_BONUS)
    }

    /**
     * How many corrections back a given bias, for the telemetry decision trace.
     *
     * Without this the log records only the flip, and the personal term has to be recovered offline by
     * subtracting the spatial and language terms from the margin — which is inference, and inference is
     * exactly what a see-saw between two keys defeats.
     */
    fun evidence(observed: Int, candidate: Int): Int =
        if (observed == candidate) 0 else netEvidence(observed, candidate)

    fun hasBias(observed: Int): Boolean = biasEnabled && counts.keys.any { key ->
        (key shr 32).toInt() == observed && netEvidence(observed, key.toInt()) >= MIN_EVIDENCE
    }

    internal fun clearForTests() {
        counts.clear()
        appContext = null
    }

    private val KEY_ROWS = listOf("1234567890-", "qwertyuiop", "asdfghjkl;", "zxcvbnm,./")

    internal fun arePhysicalNeighbours(first: Int, second: Int): Boolean {
        val a = gridPosition(first) ?: return false
        val b = gridPosition(second) ?: return false
        return kotlin.math.abs(a.first - b.first) <= 1 && kotlin.math.abs(a.second - b.second) <= 1
    }

    private fun physicalKey(code: Int): Char? = when {
        code in 'a'.code..'z'.code -> code.toChar()
        ZhuyinCodec.isCompositionChar(code.toChar()) -> ZhuyinCodec.daqianHintFor(code)?.singleOrNull()
        else -> null
    }

    private fun pairKey(observed: Int, expected: Int): Long =
        (observed.toLong() shl 32) or (expected.toLong() and 0xffffffffL)

    private fun encodeKey(key: Long): String = "${(key shr 32).toInt().toString(16)}-${key.toInt().toString(16)}"

    private fun decodeKey(raw: String): Long? {
        val fields = raw.split('-', limit = 2)
        if (fields.size != 2) return null
        val observed = fields[0].toIntOrNull(16) ?: return null
        val expected = fields[1].toIntOrNull(16) ?: return null
        return pairKey(observed, expected)
    }
}
