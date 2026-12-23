/*
 * Copyright (C) 2024-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.smartbar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import dev.patrickgold.florisboard.ime.input.LocalInputFeedbackController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.core.InputProfile
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.nlp.ClipboardSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.jetpref.datastore.model.collectAsState
import org.florisboard.lib.compose.conditional
import org.florisboard.lib.compose.florisHorizontalScroll
import org.florisboard.lib.snygg.SnyggSelector
import org.florisboard.lib.snygg.ui.SnyggBox
import org.florisboard.lib.snygg.ui.SnyggColumn
import org.florisboard.lib.snygg.ui.SnyggIcon
import org.florisboard.lib.snygg.ui.SnyggRow
import org.florisboard.lib.snygg.ui.SnyggSpacer
import androidx.compose.ui.text.font.FontWeight
import org.florisboard.lib.snygg.ui.SnyggText
import dev.patrickgold.florisboard.dictate.ui.LegacyLayoutState

val CandidatesRowScrollbarHeight = 2.dp

/**
 * Shared open/closed state for the expanded Chinese-candidate grid. The collapse/expand chevron lives
 * in the Smartbar ([ChineseCandidatesBar]) while the grid itself is drawn as an overlay on top of the
 * keys ([ChineseCandidatesOverlay] in TextInputLayout), so both need to read/write the same flag. It is
 * a process-singleton because there is only ever one active IME view.
 */
object ChineseCandidatesExpansion {
    var expanded by mutableStateOf(false)
}

/**
 * The collapsed Chinese candidate bar shown inside the existing (fixed-height) Smartbar while composing.
 * Candidates scroll horizontally like Gboard; the ⌄ toggles the full-screen-style overlay grid without
 * changing the keyboard's height (so nothing shifts). Sized to exactly one Smartbar row.
 */
@Composable
fun ChineseCandidatesBar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val nlpManager by context.nlpManager()
    val candidates by nlpManager.activeCandidatesFlow.collectAsState()
    val expanded = ChineseCandidatesExpansion.expanded

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(FlorisImeSizing.smartbarHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            CandidatesRow()
        }
        IconButton(
            onClick = { ChineseCandidatesExpansion.expanded = !expanded },
            enabled = candidates.isNotEmpty(),
            modifier = Modifier
                .fillMaxHeight()
                .width(48.dp),
        ) {
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse candidates" else "Expand candidates",
                tint = Color.White.copy(alpha = if (candidates.isNotEmpty()) 0.92f else 0.30f),
            )
        }
    }
}

/**
 * The expanded Chinese candidate grid, drawn as an overlay covering the keys (Samsung-style) so opening
 * it never resizes the keyboard or pushes the host app. Each candidate is a chip sized to its own text
 * inside a wrapping [FlowRow], so multi-character phrases render in full instead of being truncated to
 * "控…" the way a fixed-column grid did. Rendered by TextInputLayout inside the keyboard [Box]; a no-op
 * clickable swallows taps in the gaps so they can't fall through to the hidden keys. [endPadding] keeps the
 * candidates clear of the languages down the right edge.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChineseCandidatesOverlay(modifier: Modifier = Modifier, endPadding: Dp = 0.dp) {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val nlpManager by context.nlpManager()
    val subtypeManager by context.subtypeManager()
    val editorInstance by context.editorInstance()
    val activeSubtype by subtypeManager.activeSubtypeFlow.collectAsState()
    val activeContent by editorInstance.activeContentFlow.collectAsState()
    val longPressDelay by prefs.keyboard.longPressDelay.collectAsState()

    val isChinese = InputProfile.from(activeSubtype)?.usesChineseConversion == true
    val composing = isChinese && activeContent.composingText.isNotBlank()
    // Auto-collapse once composing ends (commit / delete / profile switch) so the overlay never lingers.
    LaunchedEffect(composing) {
        if (!composing) ChineseCandidatesExpansion.expanded = false
    }
    if (!composing || !ChineseCandidatesExpansion.expanded) return

    val candidates by nlpManager.activeCandidatesFlow.collectAsState()
    val absorbTaps = remember { MutableInteractionSource() }
    Box(
        // [modifier] already carries matchParentSize() from the caller, sizing this to the key area.
        modifier = modifier
            .background(Color.Black)
            // Absorb taps that land between chips so they never reach the keys underneath.
            .clickable(interactionSource = absorbTaps, indication = null) {},
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 8.dp, end = 8.dp + endPadding, top = 8.dp, bottom = 8.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                candidates.forEachIndexed { index, candidate ->
                    CandidateItem(
                        modifier = Modifier
                            .height(46.dp)
                            .wrapContentWidth()
                            .widthIn(min = 46.dp),
                        candidate = candidate,
                        // Non-CLASSIC so the chip sizes to its content instead of a fixed column width.
                        displayMode = CandidatesDisplayMode.DYNAMIC_SCROLLABLE,
                        isChineseProfile = true,
                        // The expanded grid scrolls VERTICALLY (Column + FlowRow above), so a horizontal
                        // swipe here is not the grid's to claim — SWIPE mode keeps it, as before.
                        rowIsScrollable = false,
                        onClick = { keyboardManager.commitCandidate(candidates[index]) },
                        onLongPress = {
                            val candidateItem = candidates[index]
                            if (candidateItem.isEligibleForUserRemoval) {
                                nlpManager.removeSuggestion(subtypeManager.activeSubtype, candidateItem)
                            } else {
                                false
                            }
                        },
                        longPressDelay = longPressDelay.toLong(),
                    )
                }
            }
        }
    }
}

@Composable
fun CandidatesRow(modifier: Modifier = Modifier) {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val nlpManager by context.nlpManager()
    val subtypeManager by context.subtypeManager()
    val activeSubtype by subtypeManager.activeSubtypeFlow.collectAsState()
    val isChineseProfile = InputProfile.from(activeSubtype)?.usesChineseConversion == true

    val displayMode by prefs.suggestion.displayMode.collectAsState()
    val candidates by nlpManager.activeCandidatesFlow.collectAsState()
    // Read once per composition instead of a synchronous pref get() per candidate on every keystroke
    // (the candidates row recomposes on each character — issue: typing jank).
    val longPressDelay by prefs.keyboard.longPressDelay.collectAsState()

    // Hoisted because the items need it too: while a finger is down on a scrollable row, SWIPE mode has
    // to stand aside or its Initial-pass interceptor eats the scroll (see LegacyLayoutState.candidatesTouch).
    val rowIsScrollable = candidates.size > 1 &&
        (isChineseProfile || displayMode == CandidatesDisplayMode.DYNAMIC_SCROLLABLE)
    SnyggRow(
        elementName = FlorisImeUi.SmartbarCandidatesRow.elementName,
        modifier = modifier
            .fillMaxSize()
            .conditional(rowIsScrollable) {
                florisHorizontalScroll(scrollbarHeight = CandidatesRowScrollbarHeight)
            },
        horizontalArrangement = if (isChineseProfile || candidates.size > 1) {
            Arrangement.Start
        } else {
            Arrangement.Center
        },
    ) {
        if (candidates.isNotEmpty()) {
            val nonChineseCandidateModifier = if (candidates.size == 1) {
                Modifier
                    .fillMaxHeight()
                    .weight(1f, fill = false)
            } else {
                Modifier
                    .fillMaxHeight()
                    .conditional(displayMode == CandidatesDisplayMode.CLASSIC) {
                        weight(1f)
                    }
                    .conditional(displayMode != CandidatesDisplayMode.CLASSIC) {
                        wrapContentWidth().widthIn(max = 160.dp)
                    }
            }
            val list = when (displayMode) {
                CandidatesDisplayMode.CLASSIC -> if (isChineseProfile) {
                    candidates
                } else {
                    candidates.subList(0, 3.coerceAtMost(candidates.size))
                }
                else -> candidates
            }
            for ((n, candidate) in list.withIndex()) {
                val candidateModifier = if (isChineseProfile) {
                    // Left anchoring remains stable, but short Han candidates no longer waste a
                    // three-character fixed slot. This fits roughly 5 one-character, 4 two-character,
                    // or 3 longer phrases before horizontal scrolling is needed.
                    val codePointCount = candidate.text.toString().let {
                        it.codePointCount(0, it.length)
                    }
                    val slotWidth = when (codePointCount) {
                        0, 1 -> 64.dp
                        2 -> 78.dp
                        3 -> 96.dp
                        4 -> 116.dp
                        else -> 148.dp
                    }
                    Modifier
                        .fillMaxHeight()
                        .width(slotWidth)
                } else {
                    nonChineseCandidateModifier
                }
                if (n > 0) {
                    SnyggSpacer(
                        elementName = FlorisImeUi.SmartbarCandidateSpacer.elementName,
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight(0.6f)
                            .align(Alignment.CenterVertically),
                    )
                }
                CandidateItem(
                    modifier = candidateModifier,
                    candidate = candidate,
                    displayMode = displayMode,
                    isChineseProfile = isChineseProfile,
                    rowIsScrollable = rowIsScrollable,
                    onClick = {
                        // Can't use candidate directly
                        keyboardManager.commitCandidate(candidates[n])
                    },
                    onLongPress = {
                        // Can't use candidate directly
                        val candidateItem = candidates[n]
                        if (candidateItem.isEligibleForUserRemoval) {
                            nlpManager.removeSuggestion(subtypeManager.activeSubtype, candidateItem)
                        } else {
                            false
                        }
                    },
                    longPressDelay = longPressDelay.toLong(),
                )
            }
        }
    }
}

@Composable
private fun CandidateItem(
    candidate: SuggestionCandidate,
    displayMode: CandidatesDisplayMode,
    isChineseProfile: Boolean,
    rowIsScrollable: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = { },
    onLongPress: () -> Boolean = { false },
    longPressDelay: Long,
) = with(LocalDensity.current) {
    var isPressed by remember { mutableStateOf(false) }

    val elementName = if (candidate is ClipboardSuggestionCandidate) {
        FlorisImeUi.SmartbarCandidateClip
    } else {
        FlorisImeUi.SmartbarCandidateWord
    }.elementName
    // Remembered so recomposing the row on each keystroke doesn't allocate a fresh map (which, as an
    // unstable arg to the Snygg composables below, would also defeat their skipping) — reduces the
    // per-keystroke recomposition + GC churn behind the typing jank.
    val autoCommit = candidate.isEligibleForAutoCommit
    val attributes = remember(autoCommit) { mapOf("auto-commit" to if (autoCommit) 1 else 0) }
    val selector = if (isPressed) SnyggSelector.PRESSED else SnyggSelector.NONE

    SnyggRow(
        elementName = elementName,
        attributes = attributes,
        selector = selector,
        modifier = modifier
            .candidatePress(
                scrollable = rowIsScrollable,
                longPressDelay = longPressDelay,
                onPressed = { isPressed = it },
                onClick = onClick,
                onLongPress = onLongPress,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (candidate.icon != null) {
            SnyggBox(
                elementName = "$elementName-icon",
                attributes = attributes,
                selector = selector,
            ) {
                SnyggIcon(imageVector = candidate.icon!!)
            }
        }
        SnyggColumn(
            modifier = if (displayMode == CandidatesDisplayMode.CLASSIC) Modifier.weight(1f) else Modifier,
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SnyggText(
                elementName = "$elementName-text",
                attributes = attributes,
                selector = selector,
                // Gboard-style: bold the suggestion that will be auto-applied (autocorrect), so it's clear
                // what will replace the typed word; other suggestions stay normal weight (issue #150).
                fontWeight = if (autoCommit) FontWeight.Bold else null,
                fontSize = if (isChineseProfile) 22.sp else null,
                text = candidate.text.toString(),
            )
            if (!isChineseProfile && candidate.secondaryText != null) {
                SnyggText(
                    elementName = "$elementName-secondary-text",
                    attributes = attributes,
                    selector = selector,
                    text = candidate.secondaryText!!.toString(),
                )
            }
        }
    }
}

/**
 * The press on a candidate: it buzzes when the finger lands, goes in when it lifts, and lets a sideways swipe scroll
 * the row instead.
 */
@Composable
internal fun Modifier.candidatePress(
    scrollable: Boolean,
    longPressDelay: Long,
    onPressed: (Boolean) -> Unit,
    onClick: () -> Unit,
    onLongPress: () -> Boolean,
): Modifier {
    // Candidate selection (incl. Chinese pinyin/Zhuyin words) had no haptic — keys buzz on press but picking
    // a suggestion didn't. Fire the same keyPress feedback on touch-down so choosing a candidate feels
    // identical to a key. Respects all the input-feedback prefs (haptic/audio on/off, system settings).
    val inputFeedbackController = LocalInputFeedbackController.current
    val scrolls by rememberUpdatedState(scrollable)
    val delay by rememberUpdatedState(longPressDelay)
    val pressed by rememberUpdatedState(onPressed)
    val click by rememberUpdatedState(onClick)
    val longPress by rememberUpdatedState(onLongPress)
    return this
        .pointerInput(Unit) {
            awaitEachGesture {
                // Two things have to stand aside for this row to scroll. The down is deliberately NOT
                // consumed. The row above is horizontally scrollable for
                // Chinese, but a consumed down stops an ancestor's drag detection from ever starting,
                // so the scroll never engaged and the swipe fell through to the keyboard's global
                // gesture handling — which opened the voice-input UI instead of scrolling. Leaving the
                // down unconsumed lets the scroller claim the gesture once it passes touch slop;
                // waitForUpOrCancellation then returns null and no candidate is committed, which is
                // what a scroll should do. A stationary press is unaffected: nothing else claims it,
                // so the up still arrives and still counts as a tap.
                awaitFirstDown()
                pressed(true)
                // And SWIPE mode has to stand aside, because it intercepts horizontal drags on the
                // Initial pass and consumes them — winning over the scroller no matter what this
                // handler does. Same carve-out the space and backspace keys already use (issue #188).
                if (scrolls) LegacyLayoutState.candidatesTouch.value = true
                inputFeedbackController.keyPress()
                var upOrCancel: PointerInputChange? = null
                try {
                    upOrCancel = withTimeout(delay) {
                        waitForUpOrCancellation()
                    }
                    upOrCancel?.let { if (it.pressed != it.previousPressed) it.consume() }
                } catch (_: PointerEventTimeoutCancellationException) {
                    if (longPress()) {
                        upOrCancel = null
                        pressed(false)
                    }
                    waitForUpOrCancellation()?.let { if (it.pressed != it.previousPressed) it.consume() }
                }
                if (upOrCancel != null) {
                    click()
                }
                pressed(false)
                LegacyLayoutState.candidatesTouch.value = false
            }
        }
}
