/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.text.keyboard

/**
 * Phase 3 of the adaptive touch model — the language-model half of the Gboard/Apple approach. The NLP layer
 * publishes, for the current composing prefix, how likely each letter is to be the NEXT one (derived from the
 * dictionary). `TextKeyboard.getKeyForPos` combines that with the touch position so that a *borderline* tap —
 * one that lands near the boundary between two keys — resolves toward the likelier key. This is "dynamic
 * target resizing": the effective hit target of a likely key grows and an unlikely one shrinks, per keystroke.
 *
 * Deliberately conservative: only taps within [AMBIGUOUS_MARGIN] of a key's left/right edge are ever
 * reconsidered, and a neighbour must beat the box-hit key by [FLIP_MARGIN] in combined (spatial + LM) score.
 * A clean centre tap is never touched, so normal typing is unaffected. Values are tune-by-feel.
 */
object AdaptiveTouchModel {
    // Gaussian touch spread as a fraction of key width (the σ in the spatial likelihood). A clean centre tap
    // scores ~0; an adjacent key (≈1 width away) scores ≈ -1/(2·SIGMA²), a strong penalty that protects
    // deliberate taps from being stolen. Widened 0.5→0.6 so a fast typist's vertical/positional scatter within
    // a key doesn't tank the score and block a legitimate LM correction.
    const val SIGMA = 0.6f
    // LINEAR language bonus: a key's score gets + LAMBDA * P(next=key). Predicted keys are rewarded (0..LAMBDA)
    // but an unpredicted key is NOT penalised, so a clean centre tap on any key is safe. Raised 0.9→1.6 to fix
    // a SYSTEMATIC one-key offset (user reliably lands on 'k' meaning 'l'): when the LM is near-certain (P≈1),
    // this now overcomes a tap sitting well inside the neighbouring key, not just one on the border. Verified
    // still safe for genuine centre hits on a valid letter — spatial (−1/(2σ²)≈−1.4 for an adjacent key)
    // dominates unless the tap is already offset toward the predicted key. Short prefixes are gated out in the
    // NLP layer, so first/second-letter taps get no bias (kills the old a→q over-correction class).
    // Back to 0.9: at 1.6 the language model could also override a clean tap.
    const val LAMBDA = 0.9
    // A neighbour must beat the box-hit key by this combined-score margin to steal the tap (hysteresis).
    const val FLIP_MARGIN = 0.15

    @Volatile
    var enabled: Boolean = true

    // Character code (Latin letter or Daqian symbol) -> normalized likelihood of being the next key. Empty
    // means no bias, in which case getKeyForPos falls back to the plain box hit.
    @Volatile
    var nextKeyWeights: Map<Int, Double> = emptyMap()

    /** Publish the next-key distribution for the active English, Pinyin, or Daqian prefix. */
    fun publish(enabled: Boolean, weights: Map<Int, Double>) {
        this.nextKeyWeights = weights
        // An enabled resolver with no language weights is not neutral: its spatial score can undo the
        // keyboard's deliberately biased touch bounds and steal a tap for the nearest visual key centre.
        // Treat an empty distribution as disabled so mode switches are deterministic.
        this.enabled = enabled && weights.isNotEmpty()
    }

    /** Drop any stale bias before a mode switch or when the current prefix has no useful distribution. */
    fun clear() {
        nextKeyWeights = emptyMap()
        enabled = false
    }
}
