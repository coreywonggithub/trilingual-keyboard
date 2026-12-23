/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.dictate.DictatePromptsLayout
import dev.patrickgold.florisboard.dictate.ui.MiddleLight
import dev.patrickgold.florisboard.dictate.ui.MiddleLightTouchSize
import dev.patrickgold.florisboard.dictate.ui.ModelMenuOverlay
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.media.emoji.EmojiSearchPanel
import dev.patrickgold.florisboard.ime.smartbar.BarTool
import dev.patrickgold.florisboard.ime.smartbar.ChineseCandidatesExpansion
import dev.patrickgold.florisboard.ime.smartbar.ChineseCandidatesOverlay
import dev.patrickgold.florisboard.ime.smartbar.IncognitoDisplayMode
import dev.patrickgold.florisboard.ime.smartbar.InlineSuggestionsStyleCache
import dev.patrickgold.florisboard.ime.smartbar.LanguageCapsule
import dev.patrickgold.florisboard.ime.smartbar.LanguageRailWidth
import dev.patrickgold.florisboard.ime.smartbar.Smartbar
import dev.patrickgold.florisboard.ime.smartbar.ToolBar
import dev.patrickgold.florisboard.ime.smartbar.ToolBarLayout
import dev.patrickgold.florisboard.ime.smartbar.enabledLanguages
import dev.patrickgold.florisboard.ime.smartbar.quickaction.QuickActionsOverflowPanel
import dev.patrickgold.florisboard.ime.text.keyboard.SplitKeyboardGeometry
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboardLayout
import dev.patrickgold.florisboard.ime.text.keyboard.isKeyboardSplit
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.jetpref.datastore.model.collectAsState
import org.florisboard.lib.compose.stringRes
import org.florisboard.lib.snygg.ui.SnyggIcon

@Composable
fun TextInputLayout(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()

    val prefs by FlorisPreferenceStore

    val state by keyboardManager.activeState.collectAsState()
    val evaluator by keyboardManager.activeEvaluator.collectAsState()
    val emojiSearchActive by keyboardManager.emojiSearchQuery.collectAsState()

    InlineSuggestionsStyleCache()

    val twoBars = FlorisImeSizing.twoBarsActive()
    LaunchedEffect(twoBars) { keyboardManager.isSingleBarForced = !twoBars }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        // The two bars and the split keyboard below them share these measures.
        val width = maxWidth
        val split = isKeyboardSplit(evaluator.keyboard.mode, width)
        val languages = enabledLanguages().size
        val rail = twoBars && split && languages > 1
        val railWidth = if (rail) LanguageRailWidth else 0.dp
        val wide = width >= SplitKeyboardGeometry.MIN_KEYBOARD_WIDTH_DP.dp
        val tools = BarTool.forWidth(wide)
        val languagesInBar = if (rail) 0 else languages

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(),
        ) {
            // While an emoji search is running (issue #110), the search panel takes the Smartbar's slot so the
            // keyboard layout below stays available for typing the query.
            if (emojiSearchActive != null) {
                // As tall as the bar it replaces, so the keys never move.
                if (twoBars) {
                    ToolBar(width, wide, languagesInBar, emojiSearch = true)
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(FlorisImeSizing.smartbarHeight),
                    ) {
                        EmojiSearchPanel()
                    }
                }
            } else {
                Smartbar(toolBar = if (twoBars) ({ ToolBar(width, wide, languagesInBar) }) else null)
            }
            Box {
                if (state.isActionsOverflowVisible) {
                    QuickActionsOverflowPanel(inTheBar = tools.takeIf { twoBars }, endPadding = railWidth)
                } else {
                    val incognitoDisplayMode by prefs.keyboard.incognitoDisplayMode.collectAsState()
                    // The other place for this sign is the arrow of the single bar, which two bars do not have.
                    val showIncognitoIcon = evaluator.state.isIncognitoMode &&
                        (twoBars || incognitoDisplayMode == IncognitoDisplayMode.DISPLAY_BEHIND_KEYBOARD)
                    if (showIncognitoIcon) {
                        SnyggIcon(
                            FlorisImeUi.IncognitoModeIndicator.elementName,
                            modifier = Modifier
                                .matchParentSize()
                                .align(Alignment.Center),
                            painter = painterResource(R.drawable.ic_incognito),
                        )
                    }
                    TextKeyboardLayout(evaluator = evaluator, languageRail = rail)
                    // Expanded Chinese candidate grid floats on top of the keys (Samsung-style) instead of
                    // adding a row above them, so opening it never resizes the keyboard or shifts the app.
                    ChineseCandidatesOverlay(modifier = Modifier.matchParentSize(), endPadding = railWidth)
                }
                val upperRows = FlorisImeSizing.keyboardUiHeight() - FlorisImeSizing.keyboardRowBaseHeight
                if (rail) {
                    // Above whatever covers the keys: a language is always one tap away.
                    LanguageCapsule(
                        vertical = true,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .width(LanguageRailWidth)
                            .height(upperRows),
                    )
                }
                if (twoBars && split && !state.isActionsOverflowVisible && !ChineseCandidatesExpansion.expanded) {
                    MiddleLight(
                        Modifier
                            .align(Alignment.TopCenter)
                            // The middle of the gap: the home row's left half reaches half a key past the center.
                            .offset(x = 13.dp - railWidth / 2, y = (upperRows - MiddleLightTouchSize) / 2),
                    )
                }
            }
        }
        if (twoBars) {
            val promptRow = if (emojiSearchActive == null && isPromptRowShown()) FlorisImeSizing.smartbarHeight * 1.25f else 0.dp
            val layout = ToolBarLayout.of(width, wide, tools.size, languagesInBar)
            ModelMenuOverlay(
                barHeight = promptRow + FlorisImeSizing.smartbarHeight,
                width = width,
                height = promptRow + FlorisImeSizing.smartbarHeight + FlorisImeSizing.keyboardUiHeight(),
                anchor = { kind -> tools.indexOfFirst { it.models == kind }.takeIf { it >= 0 }?.let(layout::toolCenter) },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/** The always-on row of rewording prompts above the bars (see [Smartbar]). */
@Composable
private fun isPromptRowShown(): Boolean {
    val prefs by FlorisPreferenceStore
    val rewording by prefs.dictate.rewordingEnabled.collectAsState()
    val layout by prefs.dictate.promptsLayout.collectAsState()
    return rewording && layout == DictatePromptsLayout.ROW
}
