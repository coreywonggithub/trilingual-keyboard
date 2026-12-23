/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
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

package dev.patrickgold.florisboard.ime.popup

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

/**
 * The English `o` popup on a large phone, laid out by PopupUiController.extend(): 9 items, anchored
 * right (o is right of centre), one column of room to the right of the key.
 *
 *     top row (row 1):        õ  ō  œ  ø        ← right-aligned, ordered indices 0..3
 *     bottom row (row 0):  ò  ö  ó  9  ô        ← ordered indices 4..8, `9` (the hint) sits above the key
 *                                   [o]
 *
 * Pixel values are what extend() computes for a 105.6 × 154.6 px touch cell.
 */
class PopupElementAtTest : FunSpec({
    val elemW = 103.8f
    val elemH = 126.5f
    val extLeft = 546.3f
    val extRight = extLeft + 5 * elemW
    val extTop = 97.75f
    val keyTop = 414.06f
    val bottomLimit = keyTop + 0.9f * (elemH / 0.4f)

    fun at(x: Float, y: Float, row0: Int = 5, row1: Int = 4, anchorLeft: Boolean = false) = popupElementAt(
        x = x, y = y, extLeft = extLeft, extTop = extTop, extRight = extLeft + row0 * elemW,
        elemWidth = elemW, elemHeight = elemH, row0count = row0, row1count = row1,
        anchorLeft = anchorLeft, bottomLimit = bottomLimit,
    )
    fun colX(column: Int) = extLeft + (column + 0.5f) * elemW
    val topRowY = extTop + 0.5f * elemH
    val bottomRowY = extTop + 1.5f * elemH

    test("a finger on the drawn ö selects ö, not the õ drawn above it (Köln → kõ)") {
        at(colX(1), bottomRowY) shouldBe 5
    }

    test("a finger on the drawn õ selects õ") {
        at(colX(1), topRowY) shouldBe 0
    }

    test("every drawn cell selects itself") {
        for (column in 0 until 5) at(colX(column), bottomRowY) shouldBe 4 + column
        for (column in 1 until 5) at(colX(column), topRowY) shouldBe column - 1
    }

    test("still on the key, the hint above it stays selected") {
        at(909.6f, keyTop + 63f) shouldBe 7
    }

    test("in the gap between the key and the popup, the bottom row is selected") {
        at(colX(1), keyTop - 10f) shouldBe 5
    }

    test("a little above the popup keeps the top row; well above abandons it") {
        at(colX(2), extTop - 0.5f * elemH) shouldBe 1
        at(colX(2), extTop - 1.1f * elemH) shouldBe null
    }

    test("past the side: clamps within one element, abandons beyond it") {
        at(extLeft - 0.5f * elemW, bottomRowY) shouldBe 4
        at(extRight + 0.5f * elemW, bottomRowY) shouldBe 8
        at(extLeft - 1.1f * elemW, bottomRowY) shouldBe null
    }

    test("the empty top-left corner of a right-anchored popup clamps to the top row's first item") {
        at(colX(0), topRowY) shouldBe 0
    }

    test("a left-anchored popup's shorter top row is left-aligned") {
        at(colX(4), topRowY, anchorLeft = true) shouldBe 3
        at(colX(0), topRowY, anchorLeft = true) shouldBe 0
    }

    test("a one-row popup ignores height inside its band, as before") {
        at(colX(1), extTop + 0.5f * elemH, row0 = 3, row1 = 0) shouldBe 1
        at(colX(1), keyTop + 60f, row0 = 3, row1 = 0) shouldBe 1
        at(colX(1), extTop - 0.5f * elemH, row0 = 3, row1 = 0) shouldBe 1
    }
})
