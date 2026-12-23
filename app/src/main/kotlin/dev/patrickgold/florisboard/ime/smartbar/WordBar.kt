/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.ime.smartbar

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.dictate.DictateController
import dev.patrickgold.florisboard.dictate.ui.DictateSmartbarUi
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.core.InputProfile
import dev.patrickgold.florisboard.ime.media.emoji.EmojiSearchPanel
import dev.patrickgold.florisboard.ime.nlp.ClipboardSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.NlpInlineAutofill
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.jetpref.datastore.model.collectAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.florisboard.lib.android.AndroidVersion
import org.florisboard.lib.snygg.ui.rememberSnyggThemeQuery

/**
 * What the bar above the keys shows between the light and the languages. One bar for everything: it never changes
 * its height, so neither the keys nor the app ever move.
 */
internal enum class BarUse {
    TOOLS,
    /** The words for what is being typed. */
    WORDS,
    /** Recording, transcribing, and what came of it. */
    DICTATION,
    /** What the password manager offers. */
    PASSWORDS,
    EMOJI_SEARCH;

    /** A folded phone gives the light's place to the words; while dictating the light is the button. */
    fun keepsLight(wide: Boolean): Boolean = when (this) {
        TOOLS, DICTATION -> true
        WORDS, PASSWORDS -> wide
        EMOJI_SEARCH -> false
    }

    /**
     * A folded phone gives the languages' place away too, but not to English words: there are few of them, and a
     * Chinese word often follows an English one without a space. While [picking] a Chinese word the words have the
     * whole bar; the moment it is in, the languages are back.
     */
    fun keepsLanguages(wide: Boolean, picking: Boolean = false): Boolean =
        wide || this == TOOLS || this == WORDS && !picking

    companion object {
        /** The bar outlives a finished word by this much, so it does not switch back and forth between two words. */
        const val LINGER_MS = 1000L
        /** After an unfinished English word the tools come back. The next letter brings the words again. */
        const val IDLE_WORD_MS = 3000L
        /** A word counts as typed if a letter or backspace was pressed this recently: not when a tap lands on a word. */
        const val TYPED_MS = 2500L

        fun of(
            emojiSearch: Boolean,
            dictating: Boolean,
            passwords: Boolean,
            composing: Boolean,
            chinese: Boolean,
            typed: Boolean,
            hasWords: Boolean,
        ): BarUse = when {
            emojiSearch -> EMOJI_SEARCH
            dictating -> DICTATION
            passwords -> PASSWORDS
            composing && (chinese || typed && hasWords) -> WORDS
            else -> TOOLS
        }
    }
}

/**
 * What the bar shows right now, and the way back to the tools. [picking] is true only while a Chinese word is open;
 * [use] stays on the words a little longer.
 */
internal class BarState(val use: BarUse, val chinese: Boolean, val picking: Boolean, val showTools: () -> Unit)

@Composable
internal fun rememberBarState(emojiSearch: Boolean): BarState {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val nlpManager by context.nlpManager()
    val editorInstance by context.editorInstance()
    val subtypeManager by context.subtypeManager()

    val subtype by subtypeManager.activeSubtypeFlow.collectAsState()
    val chinese = InputProfile.from(subtype)?.usesChineseConversion == true
    val composing by remember(editorInstance) {
        editorInstance.activeContentFlow.map { it.composingText }.distinctUntilChanged()
    }.collectAsState(initial = "")
    val words by nlpManager.activeCandidatesFlow.collectAsState()
    val dictation by DictateController.state.collectAsState()
    val autofill by NlpInlineAutofill.suggestions.collectAsState()
    val hasPasswords = AndroidVersion.ATLEAST_API30_R && autofill.isNotEmpty()

    // Put aside with the dots: this word until the next letter, the passwords until the next field.
    var wordAside by remember { mutableStateOf<String?>(null) }
    var passwordsAside by remember { mutableStateOf(false) }
    LaunchedEffect(hasPasswords) { if (!hasPasswords) passwordsAside = false }

    val typed = remember(composing, words) {
        keyboardManager.inputEventDispatcher.typedWithin(BarUse.TYPED_MS)
    }
    val use = BarUse.of(
        emojiSearch = emojiSearch,
        dictating = dictation !is DictateController.UiState.Idle,
        passwords = hasPasswords && !passwordsAside,
        composing = composing.isNotBlank() && composing != wordAside,
        chinese = chinese,
        typed = typed,
        hasWords = words.isNotEmpty(),
    )
    var wordsShown by remember { mutableStateOf(false) }
    LaunchedEffect(use, composing, chinese) {
        if (composing != wordAside) wordAside = null
        when (use) {
            BarUse.WORDS -> {
                wordsShown = true
                if (chinese) return@LaunchedEffect
                delay(BarUse.IDLE_WORD_MS)
            }
            BarUse.TOOLS -> if (wordsShown) delay(BarUse.LINGER_MS)
            else -> Unit
        }
        wordsShown = false
    }
    val shown = when (use) {
        BarUse.TOOLS, BarUse.WORDS -> if (wordsShown) BarUse.WORDS else BarUse.TOOLS
        else -> use
    }
    return BarState(shown, chinese, picking = chinese && use == BarUse.WORDS && shown == BarUse.WORDS) {
        if (shown == BarUse.PASSWORDS) passwordsAside = true
        if (shown == BarUse.WORDS) wordAside = composing
        wordsShown = false
    }
}

/** Everything the bar can show in place of the tools. */
@Composable
internal fun BarContent(state: BarState, wide: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val nlpManager by context.nlpManager()
    Row(modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        when (state.use) {
            BarUse.TOOLS -> Unit
            BarUse.WORDS -> {
                val words by nlpManager.activeCandidatesFlow.collectAsState()
                Words(words.filter { it !is ClipboardSuggestionCandidate }, state, wide)
            }
            BarUse.DICTATION -> {
                val dictation by DictateController.state.collectAsState()
                // The living light beside it already is the dot and the blob.
                DictateSmartbarUi(dictation, showLight = false)
            }
            BarUse.PASSWORDS -> {
                val autofill by NlpInlineAutofill.suggestions.collectAsState()
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (AndroidVersion.ATLEAST_API30_R) InlineSuggestionsUi(autofill)
                }
                BarDots(onTap = state.showTools)
            }
            BarUse.EMOJI_SEARCH -> EmojiSearchPanel()
        }
    }
}

private val WordGap = 12.dp

/** The words close together from the left; what does not fit fades out and can be swiped to, or opened with the arrow. */
@Composable
private fun Words(words: List<SuggestionCandidate>, state: BarState, wide: Boolean) {
    val scroll = rememberScrollState()
    LaunchedEffect(words) { scroll.scrollTo(0) }
    val overflows = scroll.maxValue in 1 until Int.MAX_VALUE
    val expanded = ChineseCandidatesExpansion.expanded
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .fadingEnd(scroll)
                .horizontalScroll(scroll),
        ) {
            words.forEachIndexed { n, word -> Word(word, n, overflows, wide) }
        }
        when {
            // Chinese has to be chosen anyway; the arrow opens the full list over the keys.
            state.chinese -> if (words.isNotEmpty() && (overflows || expanded)) {
                BarArrow(
                    open = expanded,
                    label = if (expanded) "Collapse candidates" else "Expand candidates",
                ) { ChineseCandidatesExpansion.expanded = !expanded }
            }
            words.isNotEmpty() -> BarDots(onTap = state.showTools)
        }
    }
}

@Composable
private fun Word(word: SuggestionCandidate, index: Int, scrollable: Boolean, wide: Boolean) {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val nlpManager by context.nlpManager()
    val subtypeManager by context.subtypeManager()
    val longPressDelay by prefs.keyboard.longPressDelay.collectAsState()
    var pressed by remember { mutableStateOf(false) }
    val color = rememberSnyggThemeQuery(FlorisImeUi.SmartbarCandidateWord.elementName).foreground(default = Color.White)
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .candidatePress(
                scrollable = scrollable,
                longPressDelay = longPressDelay.toLong(),
                onPressed = { pressed = it },
                // The list can change under the finger: what counts is what stands there when it lifts.
                onClick = { nlpManager.activeCandidates.getOrNull(index)?.let(keyboardManager::commitCandidate) },
                onLongPress = {
                    val candidate = nlpManager.activeCandidates.getOrNull(index)
                    candidate != null && candidate.isEligibleForUserRemoval &&
                        nlpManager.removeSuggestion(subtypeManager.activeSubtype, candidate)
                },
            )
            .padding(vertical = 3.dp)
            .background(if (pressed) color.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(11.dp))
            .padding(horizontal = WordGap),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = word.text.toString(),
            modifier = Modifier.widthIn(max = 260.dp),
            color = color,
            fontSize = if (wide) 20.sp else 18.sp,
            // The word that goes in by itself with the space bar.
            fontWeight = if (word.isEligibleForAutoCommit) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Lets the last word fade out while there is more to the right. */
private fun Modifier.fadingEnd(scroll: ScrollState): Modifier = this
    .graphicsLayer {
        compositingStrategy = if (scroll.canScrollForward) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }
    .drawWithContent {
        drawContent()
        if (scroll.canScrollForward) {
            val fade = 26.dp.toPx()
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Black, Color.Transparent), startX = size.width - fade, endX = size.width,
                ),
                topLeft = Offset(size.width - fade, 0f),
                size = Size(fade, size.height),
                blendMode = BlendMode.DstIn,
            )
        }
    }
