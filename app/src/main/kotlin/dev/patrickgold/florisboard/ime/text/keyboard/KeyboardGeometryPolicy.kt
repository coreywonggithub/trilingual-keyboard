/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.text.keyboard

/**
 * Pure layout guards for touch-target adjustments.
 *
 * The ergonomic bias assumes three QWERTY letter rows plus one modifier row. Applying those assumptions to
 * Daqian Zhuyin (four symbol rows plus modifiers) distorts unrelated keys and creates overlapping targets.
 */
internal object KeyboardGeometryPolicy {
    private val qwertyRows = listOf(
        "qwertyuiop".map(Char::code),
        "asdfghjkl".map(Char::code),
        "zxcvbnm".map(Char::code),
    )

    fun isStandardQwerty(rowCount: Int, letterRows: List<List<Int>>): Boolean =
        rowCount == 4 && letterRows == qwertyRows
}
