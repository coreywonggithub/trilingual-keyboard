/*
 * Copyright (C) 2022-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.smartbar.quickaction

import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.lib.io.DefaultJsonConfig
import dev.patrickgold.jetpref.datastore.model.PreferenceSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.plus
import kotlinx.serialization.modules.polymorphic

val QuickActionJsonConfig = Json(DefaultJsonConfig) {
    classDiscriminator = "$"
    encodeDefaults = false
    ignoreUnknownKeys = true
    isLenient = false

    serializersModule += SerializersModule {
        polymorphic(QuickAction::class) {
            subclass(QuickAction.InsertKey::class, QuickAction.InsertKey.serializer())
            subclass(QuickAction.InsertText::class, QuickAction.InsertText.serializer())
            defaultDeserializer { QuickAction.InsertKey.serializer() }
        }
    }
}

@Serializable
data class QuickActionArrangement(
    val stickyAction: QuickAction?,
    val dynamicActions: List<QuickAction>,
    val hiddenActions: List<QuickAction>,
    /** Which [QuickActionArrangement.Serializer] migrations this arrangement has had. 0 = saved before v179. */
    val version: Int = 0,
) {
    operator fun contains(action: QuickAction): Boolean {
        return stickyAction == action || dynamicActions.contains(action) || hiddenActions.contains(action)
    }

    fun distinct(): QuickActionArrangement {
        val distinctSet = mutableSetOf<QuickAction>()
        if (stickyAction != null) {
            distinctSet.add(stickyAction)
        }
        val distinctDynamicActions = dynamicActions.filter { distinctSet.add(it) }
        val distinctHiddenActions = hiddenActions.filter { distinctSet.add(it) }
        return QuickActionArrangement(
            stickyAction = stickyAction,
            dynamicActions = distinctDynamicActions,
            hiddenActions = distinctHiddenActions,
            version = version,
        )
    }

    /**
     * v179: the GIF button used to sit 14th in the bar, so a phone-width bar (about [NARROW_BAR_SLOTS]
     * buttons) never reached it and only a foldable's open screen showed it. Moves it to second place, once:
     * the result carries [CURRENT_VERSION], so a later move or hide by the user sticks. Redo gives up its
     * slot in the narrow bar rather than paste. A hidden or sticky GIF button stays where the user put it.
     */
    internal fun withGifInNarrowBar(): QuickActionArrangement {
        if (version >= 1) return this
        val gif = QuickAction.InsertKey(TextKeyData.IME_UI_MODE_GIF)
        val redo = QuickAction.InsertKey(TextKeyData.REDO)
        if (dynamicActions.indexOf(gif) < NARROW_BAR_SLOTS) return copy(version = CURRENT_VERSION)
        val actions = (dynamicActions - gif).toMutableList()
        actions.add(1, gif)
        if (actions.indexOf(redo) in 0 until NARROW_BAR_SLOTS) {
            actions.remove(redo)
            actions.add(NARROW_BAR_SLOTS.coerceAtMost(actions.size), redo)
        }
        return copy(dynamicActions = actions, version = CURRENT_VERSION)
    }

    companion object {
        const val CURRENT_VERSION = 1

        /** How many buttons fit beside the overflow button on a phone-width bar (the N6's cover screen). */
        const val NARROW_BAR_SLOTS = 7

        val Default = QuickActionArrangement(
            version = CURRENT_VERSION,
            // Dictate's flagship action: the AI voice panel is always one tap away in the Smartbar.
            stickyAction = QuickAction.InsertKey(TextKeyData.IME_UI_MODE_DICTATE),
            dynamicActions = listOf(
                // Default visible order requested by the user. The live prompt is no longer a Smartbar
                // button – it lives as a chip inside the prompt panel/row – so only the panel opener
                // (DICTATE_PROMPTS) remains here.
                QuickAction.InsertKey(TextKeyData.DICTATE_PROMPTS),
                // GIF search panel (KLIPY): early, so the bar of a folded phone shows it too. It asks for a
                // free KLIPY API key until one is added in settings.
                QuickAction.InsertKey(TextKeyData.IME_UI_MODE_GIF),
                QuickAction.InsertKey(TextKeyData.CLIPBOARD_SELECT_ALL),
                QuickAction.InsertKey(TextKeyData.UNDO),
                QuickAction.InsertKey(TextKeyData.CLIPBOARD_CUT),
                QuickAction.InsertKey(TextKeyData.CLIPBOARD_COPY),
                QuickAction.InsertKey(TextKeyData.CLIPBOARD_PASTE),
                QuickAction.InsertKey(TextKeyData.REDO),
                QuickAction.InsertKey(TextKeyData.SETTINGS),
                // Gboard-style split for a foldable's inner screen; does nothing on phone-width screens.
                QuickAction.InsertKey(TextKeyData.TOGGLE_SPLIT_LAYOUT),
                QuickAction.InsertKey(TextKeyData.TOGGLE_FLOATING_WINDOW),
                QuickAction.InsertKey(TextKeyData.TOGGLE_RESIZE_MODE),
                QuickAction.InsertKey(TextKeyData.IME_UI_MODE_CLIPBOARD),
                QuickAction.InsertKey(TextKeyData.IME_UI_MODE_MEDIA),
                QuickAction.InsertKey(TextKeyData.TOGGLE_COMPACT_LAYOUT),
                QuickAction.InsertKey(TextKeyData.ARROW_UP),
                QuickAction.InsertKey(TextKeyData.ARROW_DOWN),
                QuickAction.InsertKey(TextKeyData.ARROW_LEFT),
                QuickAction.InsertKey(TextKeyData.ARROW_RIGHT),
                QuickAction.InsertKey(TextKeyData.CLIPBOARD_CLEAR_PRIMARY_CLIP),
                QuickAction.InsertKey(TextKeyData.LANGUAGE_SWITCH),
                // IME-switch actions (issue #122): one-tap return to the previously used keyboard, plus the
                // system keyboard picker. Useful when pairing Dictate with another IME (e.g. a Japanese
                // Kana–Kanji keyboard). Visible in the Smartbar by default; users can hide them in the editor.
                QuickAction.InsertKey(TextKeyData.SYSTEM_PREV_INPUT_METHOD),
                QuickAction.InsertKey(TextKeyData.SYSTEM_INPUT_METHOD_PICKER),
                QuickAction.InsertKey(TextKeyData.FORWARD_DELETE),
                QuickAction.InsertKey(TextKeyData.IME_HIDE_UI),
                // Re-insert / re-send the last transcription safety net (issue #111). Placed at the end
                // so it is present in the action list without taking a prominent spot at the top of the bar.
                QuickAction.InsertKey(TextKeyData.DICTATE_REINSERT),
            ),
            hiddenActions = listOf(
                // Off the bar deliberately: it persists incognito across restarts, and an accidental tap
                // silently stops both learning and telemetry. Draggable back for anyone who wants it.
                QuickAction.InsertKey(TextKeyData.TOGGLE_INCOGNITO_MODE),
            ),
        )
    }

    object Serializer : PreferenceSerializer<QuickActionArrangement> {
        override fun serialize(value: QuickActionArrangement): String {
            return QuickActionJsonConfig.encodeToString(value)
        }

        // Key codes of actions that were removed from the app; dropped from any existing stored
        // arrangement so they don't linger as "!! invalid !!". -245 = the old autocorrect-toggle
        // placeholder (autocorrect is now fully automatic).
        private val REMOVED_ACTION_CODES = setOf(-245)

        override fun deserialize(value: String): QuickActionArrangement {
            val raw: QuickActionArrangement = QuickActionJsonConfig.decodeFromString(value)
            fun QuickAction.isRemoved() = this is QuickAction.InsertKey && data.code in REMOVED_ACTION_CODES
            val stored = raw.copy(
                stickyAction = raw.stickyAction?.takeUnless { it.isRemoved() },
                dynamicActions = raw.dynamicActions.filterNot { it.isRemoved() },
                hiddenActions = raw.hiddenActions.filterNot { it.isRemoved() },
            )
            // Make newly-added known actions (e.g. the IME-switch actions, #122) show up for existing users
            // too: any Default action not already present is appended to the visible (dynamic) actions, in
            // Default order. In practice only brand-new actions are ever missing, since hiding an action
            // keeps it in the stored arrangement.
            val missing = (listOfNotNull(Default.stickyAction) + Default.dynamicActions + Default.hiddenActions)
                .filter { it !in stored }
            val complete = if (missing.isEmpty()) stored
            else stored.copy(dynamicActions = stored.dynamicActions + missing).distinct()
            return complete.withGifInNarrowBar()
        }
    }
}
