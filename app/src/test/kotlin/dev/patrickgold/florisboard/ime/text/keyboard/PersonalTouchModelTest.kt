/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.text.keyboard

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class PersonalTouchModelTest : FunSpec({
    test("learns only plausible neighbouring QWERTY corrections") {
        PersonalTouchModel.arePhysicalNeighbours('b'.code, 'n'.code) shouldBe true
        PersonalTouchModel.arePhysicalNeighbours('g'.code, 't'.code) shouldBe true
        PersonalTouchModel.arePhysicalNeighbours('q'.code, 'p'.code) shouldBe false
    }

    test("maps Daqian symbols through their physical key positions") {
        // ㄇ(A) and ㄋ(S) are adjacent on the Daqian layout.
        PersonalTouchModel.arePhysicalNeighbours('ㄇ'.code, 'ㄋ'.code) shouldBe true
        PersonalTouchModel.arePhysicalNeighbours('ㄅ'.code, 'ㄦ'.code) shouldBe false
    }

    test("the learned bias does nothing while it is switched off") {
        // Default state as of v161. The model still learns; it just stops acting.
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.biasEnabled = false
        repeat(4) { PersonalTouchModel.applyCorrection('r'.code, 't'.code, 'r'.code, dx = +0.2f, dy = 0f) }

        PersonalTouchModel.netEvidence('r'.code, 't'.code) shouldBe 4
        PersonalTouchModel.bias('r'.code, 't'.code) shouldBe 0.0
        PersonalTouchModel.hasBias('r'.code) shouldBe false
    }

    test("a one-way confusion still biases") {
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.biasEnabled = true
        repeat(2) { PersonalTouchModel.applyCorrection('r'.code, 't'.code) }
        PersonalTouchModel.netEvidence('r'.code, 't'.code) shouldBe 2
        (PersonalTouchModel.bias('r'.code, 't'.code) > 0.0) shouldBe true
    }

    test("a symmetric pair nets out to no bias in either direction") {
        // The see-saw: at MIN_EVIDENCE the raw count gives ≈0.78 each way, which overrides a spatial
        // term arguing against the flip, so whichever key is hit gets flipped to the other one.
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.biasEnabled = true
        repeat(2) { PersonalTouchModel.applyCorrection('r'.code, 't'.code) }
        repeat(2) { PersonalTouchModel.applyCorrection('t'.code, 'r'.code) }
        PersonalTouchModel.netEvidence('r'.code, 't'.code) shouldBe 0
        PersonalTouchModel.bias('r'.code, 't'.code) shouldBe 0.0
        PersonalTouchModel.bias('t'.code, 'r'.code) shouldBe 0.0
    }

    test("undoing the model's own flip retracts the bias instead of teaching its mirror") {
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.biasEnabled = true
        repeat(3) { PersonalTouchModel.applyCorrection('r'.code, 't'.code) }
        // The model flipped a tap on `r` to `t`; the user backspaced and typed `r` again.
        PersonalTouchModel.applyCorrection(observed = 't'.code, expected = 'r'.code, boxKey = 'r'.code)
        PersonalTouchModel.netEvidence('r'.code, 't'.code) shouldBe 2
        // Nothing was learned in the reverse direction — that is what used to make the pair symmetric.
        PersonalTouchModel.netEvidence('t'.code, 'r'.code) shouldBe -2
        PersonalTouchModel.bias('t'.code, 'r'.code) shouldBe 0.0
    }

    test("repeated undos retire a bias completely") {
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.biasEnabled = true
        repeat(2) { PersonalTouchModel.applyCorrection('u'.code, 'i'.code) }
        repeat(2) { PersonalTouchModel.applyCorrection(observed = 'i'.code, expected = 'u'.code, boxKey = 'u'.code) }
        PersonalTouchModel.netEvidence('u'.code, 'i'.code) shouldBe 0
        PersonalTouchModel.bias('u'.code, 'i'.code) shouldBe 0.0
    }

    test("a genuine correction after a flip is still learned") {
        // Flip on `r` to `t`, but the user retypes `y` — a real confusion, not an undo of the flip.
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.applyCorrection(observed = 't'.code, expected = 'y'.code, boxKey = 'r'.code)
        PersonalTouchModel.netEvidence('t'.code, 'y'.code) shouldBe 1
    }

    test("a correction is learned when the finger was moving toward the retyped key") {
        // `t` is to the right of `r`, and the tap landed right of centre inside `r`.
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.applyCorrection('r'.code, 't'.code, 'r'.code, dx = +0.17f, dy = 0.0f)
        PersonalTouchModel.netEvidence('r'.code, 't'.code) shouldBe 1
    }

    test("a correction from a tap moving AWAY from the retyped key is not learned") {
        // Measured on 2026-08-21: `s`→`a` taught from a tap 0.27 key-widths to the RIGHT of `s`,
        // while `a` is to the left. That is an edit, not a finger slip.
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.applyCorrection('s'.code, 'a'.code, 's'.code, dx = +0.272f, dy = 0.0f) shouldBe null
        PersonalTouchModel.netEvidence('s'.code, 'a'.code) shouldBe 0
    }

    test("a dead-centre tap teaches nothing") {
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.applyCorrection('m'.code, 'n'.code, 'm'.code, dx = +0.002f, dy = 0.0f) shouldBe null
        PersonalTouchModel.applyCorrection('n'.code, 'm'.code, 'n'.code, dx = -0.047f, dy = 0.0f) shouldBe null
    }

    test("a diagonal neighbour needs both axes to agree") {
        // `h` sits down-right of `t`: a real slip lands toward that corner, not merely below it.
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.landedToward('t'.code, 'h'.code, dx = +0.30f, dy = +0.30f) shouldBe true
        PersonalTouchModel.landedToward('t'.code, 'h'.code, dx = -0.033f, dy = +0.30f) shouldBe false
    }

    test("an unknown landing position still allows learning") {
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.applyCorrection('r'.code, 't'.code, 'r'.code, dx = Float.NaN, dy = Float.NaN)
        PersonalTouchModel.netEvidence('r'.code, 't'.code) shouldBe 1
    }

    test("a non-neighbouring retype is never learned") {
        // `t` and `e` are two keys apart, so this is editing, not a finger slip.
        PersonalTouchModel.clearForTests()
        PersonalTouchModel.applyCorrection('t'.code, 'e'.code) shouldBe null
        PersonalTouchModel.netEvidence('t'.code, 'e'.code) shouldBe 0
    }
})
