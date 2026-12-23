/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.ui

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.floats.shouldBeBetween
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import kotlin.math.PI
import kotlin.math.abs

class DictationBlobTest : FunSpec({
    val circle = (2 * PI).toFloat()
    val angles = (0 until 72).map { circle * it / 72 }
    val turns = (0..100).map { it / 100f }

    test("the outline never leaves its box and never collapses") {
        for (offset in listOf(0f, 2.1f)) for (turn in turns) for (angle in angles) {
            blobRadius(angle, turn, offset).shouldBeBetween(2f - BLOB_MAX_RADIUS, BLOB_MAX_RADIUS, 0.0001f)
        }
        // The outer layer is drawn at 0.80 of half the box.
        (0.80f * BLOB_MAX_RADIUS < 1f) shouldBe true
    }

    test("the loop has no jump, and the outline closes on itself") {
        for (angle in angles) blobRadius(angle, 1f) shouldBe (blobRadius(angle, 0f) plusOrMinus 0.0001f)
        for (turn in turns) blobRadius(circle, turn) shouldBe (blobRadius(0f, turn) plusOrMinus 0.0001f)
    }

    test("the shape really changes during the loop") {
        val moved = angles.maxOf { abs(blobRadius(it, 0.25f) - blobRadius(it, 0f)) }
        moved shouldBeGreaterThan 0.1f
    }
})
