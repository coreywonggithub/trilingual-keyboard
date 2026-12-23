/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.core.InputProfile
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.jetpref.datastore.model.collectAsState as collectPrefAsState

/**
 * One set of colors per input language, so a glance at the keyboard says which one is on.
 *
 * @property accent Behind white text and icons: the language button, the enter key, the mic.
 * @property dot The recording dot.
 * @property warm The light end of the transcribing blob; [core] is its middle and [deep] its dark end.
 * @property glow The outer glow of both, together with [core].
 */
internal data class LanguageColors(
    val accent: Color,
    val dot: Color,
    val warm: Color,
    val core: Color,
    val deep: Color,
    val glow: Color,
) {
    companion object {
        val English = LanguageColors(
            accent = Color(0xFFE8353A), dot = Color(0xFFF0383A), warm = Color(0xFFFFA040),
            core = Color(0xFFF23B3B), deep = Color(0xFFD81B8C), glow = Color(0xFFE0389A),
        )
        private val Mandarin = LanguageColors(
            accent = Color(0xFF128A66), dot = Color(0xFF1FB382), warm = Color(0xFFE8D44D),
            core = Color(0xFF1FB382), deep = Color(0xFF0E8FA8), glow = Color(0xFF17A5BD),
        )
        private val Cantonese = LanguageColors(
            accent = Color(0xFF7350F2), dot = Color(0xFF7A5CFF), warm = Color(0xFF4FB8FF),
            core = Color(0xFF7A5CFF), deep = Color(0xFFD44BE0), glow = Color(0xFFC45AF0),
        )
        private val Zhuyin = LanguageColors(
            accent = Color(0xFFAD6700), dot = Color(0xFFF0A020), warm = Color(0xFFFFE36B),
            core = Color(0xFFF0A020), deep = Color(0xFFE0662A), glow = Color(0xFFF0703A),
        )

        fun of(profile: InputProfile): LanguageColors = when (profile) {
            InputProfile.ENGLISH -> English
            InputProfile.MANDARIN -> Mandarin
            InputProfile.CANTONESE -> Cantonese
            InputProfile.ZHUYIN -> Zhuyin
        }
    }
}

/** The colors of the language being typed, or null when that is switched off or the language has none. */
@Composable
internal fun activeLanguageColors(): LanguageColors? {
    val prefs by FlorisPreferenceStore
    val enabled by prefs.theme.colorByLanguage.collectPrefAsState()
    val subtypeManager by LocalContext.current.subtypeManager()
    val subtype by subtypeManager.activeSubtypeFlow.collectAsState()
    return if (enabled) InputProfile.from(subtype)?.let(LanguageColors::of) else null
}

/** The keyboard's accent: the active language's, otherwise the one picked in the theme settings. */
@Composable
internal fun keyboardAccent(): Color {
    val prefs by FlorisPreferenceStore
    val picked by prefs.theme.accentColor.collectPrefAsState()
    return activeLanguageColors()?.accent ?: picked
}
