/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.text.keyboard

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class KeyboardGeometryPolicyTest : FunSpec({
    val qwerty = listOf(
        "qwertyuiop".map(Char::code),
        "asdfghjkl".map(Char::code),
        "zxcvbnm".map(Char::code),
    )

    test("ergonomic bias accepts the intended four-row QWERTY arrangement") {
        KeyboardGeometryPolicy.isStandardQwerty(4, qwerty) shouldBe true
    }

    test("ergonomic bias rejects the five-row Daqian arrangement") {
        val daqian = listOf(
            "ㄅㄉˇˋㄓˊ˙ㄚㄞㄢ".map(Char::code),
            "ㄆㄊㄍㄐㄔㄗㄧㄛㄟㄣ".map(Char::code),
            "ㄇㄋㄎㄑㄕㄘㄨㄜㄠㄤ".map(Char::code),
        )

        KeyboardGeometryPolicy.isStandardQwerty(5, daqian) shouldBe false
    }
})
