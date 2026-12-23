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

package dev.patrickgold.florisboard.ime.core

import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.app.AppTheme
import dev.patrickgold.florisboard.diagnostics.FlightLog
import dev.patrickgold.florisboard.dictate.DictateLanguages
import dev.patrickgold.florisboard.dictate.DictatePromptsLayout
import dev.patrickgold.florisboard.dictate.provider.ProviderRegistry
import dev.patrickgold.florisboard.ime.input.HapticVibrationMode
import dev.patrickgold.florisboard.ime.input.InputFeedbackActivationMode
import dev.patrickgold.florisboard.ime.text.gestures.SwipeAction
import dev.patrickgold.florisboard.ime.theme.ThemeMode
import dev.patrickgold.florisboard.ime.theme.extCoreTheme
import dev.patrickgold.florisboard.ime.theme.extCoreMaterialYouTheme

/** Applies fork-specific defaults to both fresh installs and the first scaffold APK. */
object TrilingualDefaultsMigrator {
    suspend fun migrateIfNeeded() {
        val prefs by FlorisPreferenceStore

        val existingSubtypes = runCatching {
            val raw = prefs.localization.subtypes.get()
            if (raw.isBlank()) emptyList() else SubtypeJsonConfig.decodeFromString<List<Subtype>>(raw)
        }.getOrDefault(emptyList())
        var requiredSubtypes = existingSubtypes.withRequiredInputProfiles()
        if (!prefs.internal.trilingualPinyinProviderMigrated.get()) {
            requiredSubtypes = requiredSubtypes.withTrilingualPinyinProviders()
        }
        if (requiredSubtypes != existingSubtypes) {
            prefs.localization.subtypes.set(SubtypeJsonConfig.encodeToString(requiredSubtypes))
        }
        if (!prefs.internal.trilingualPinyinProviderMigrated.get()) {
            prefs.internal.trilingualPinyinProviderMigrated.set(true)
        }

        // The upstream Dictate default pins a second prompt row above the Smartbar. On a tall phone
        // this makes the keyboard dominate the screen. Keep prompts available through their panel,
        // but reclaim that entire row once for users upgrading from our first scaffold APK.
        if (!prefs.internal.trilingualCompactDefaultsMigrated.get()) {
            prefs.dictate.promptsLayout.set(DictatePromptsLayout.PANEL)
            prefs.smartbar.extendedActionsExpanded.set(false)
            prefs.internal.trilingualCompactDefaultsMigrated.set(true)
        }

        // An absolute-dark look is the direction of this fork. Use the existing true-black, borderless
        // keyboard stylesheet and AMOLED settings UI as the fork defaults. This runs once, so a user
        // remains free to choose another theme afterwards without the app fighting the preference.
        if (!prefs.internal.trilingualAbsoluteDarkMigrated.get()) {
            prefs.theme.mode.set(ThemeMode.ALWAYS_NIGHT)
            prefs.theme.nightThemeId.set(extCoreTheme("floris_pure_night_borderless"))
            prefs.other.settingsTheme.set(AppTheme.AMOLED_DARK)
            prefs.internal.trilingualAbsoluteDarkMigrated.set(true)
        }

        // Keep the true-black direction, but use FlorisBoard's native Material You palette and
        // rounded key surfaces. The colors follow Android's wallpaper palette; users can still pick
        // the former borderless theme (or any other theme) afterwards.
        if (!prefs.internal.trilingualMaterialYouThemeMigrated.get()) {
            prefs.theme.mode.set(ThemeMode.ALWAYS_NIGHT)
            prefs.theme.nightThemeId.set(extCoreMaterialYouTheme("floris_pure_night_my"))
            prefs.other.settingsTheme.set(AppTheme.AMOLED_DARK)
            prefs.internal.trilingualMaterialYouThemeMigrated.set(true)
        }

        // A short, crisp direct pulse is reliable on Samsung devices and does not disappear when
        // the system-wide keyboard haptics switch is disabled. These remain normal user settings.
        if (!prefs.internal.trilingualHapticsMigrated.get()) {
            prefs.inputFeedback.hapticEnabled.set(true)
            prefs.inputFeedback.hapticActivationMode.set(InputFeedbackActivationMode.IGNORE_SYSTEM_SETTINGS)
            prefs.inputFeedback.hapticVibrationMode.set(HapticVibrationMode.USE_VIBRATOR_DIRECTLY)
            prefs.inputFeedback.hapticVibrationDuration.set(8)
            prefs.inputFeedback.hapticVibrationStrength.set(18)
            prefs.inputFeedback.hapticFeatKeyPress.set(true)
            prefs.internal.trilingualHapticsMigrated.set(true)
        }

        // The upstream provider manager treats transcription and cleanup as unrelated accounts. That
        // is useful for experts, but on a one-key OpenRouter setup it leaves cleanup pointing at the
        // unconfigured OpenAI default and makes a successful transcription appear broken. Pair cleanup
        // with the selected transcription provider once, but preserve any provider the user actually
        // configured independently.
        if (!prefs.internal.trilingualProviderPairingMigrated.get()) {
            val accounts = prefs.dictate.providerAccounts.get()
            val transcriptionId = prefs.dictate.transcriptionProviderId.get()
            val rewordingId = prefs.dictate.rewordingProviderId.get()
            val rewordingAccount = accounts[rewordingId]
            val rewordingIsUnconfigured = rewordingAccount == null ||
                (rewordingAccount.apiKey.isBlank() && rewordingAccount.chatModel.isBlank())
            if (
                transcriptionId != rewordingId &&
                rewordingIsUnconfigured &&
                ProviderRegistry.byId(transcriptionId)?.capabilities?.chat == true
            ) {
                prefs.dictate.rewordingProviderId.set(transcriptionId)
            }
            prefs.internal.trilingualProviderPairingMigrated.set(true)
        }

        // V60: make the recorder's first/default language explicitly Taiwanese Mandarin. A bare
        // automatic/English hint lets many OpenAI-compatible ASR providers choose Simplified Chinese.
        // The final local script guard still runs after cleanup, but selecting zh-TW up front also gives
        // the ASR and cleanup prompts the right language intent. Preserve an explicit non-English choice
        // (for example German or Cantonese); only replace the inherited automatic/English default.
        if (!prefs.internal.trilingualTraditionalDictationDefaultMigrated.get()) {
            val selectedCodes = DictateLanguages.parseSelection(prefs.dictate.inputLanguages.get())
                .map { it.code }
                .toMutableList()
            if ("zh-TW" !in selectedCodes) {
                selectedCodes.add(0, "zh-TW")
                prefs.dictate.inputLanguages.set(selectedCodes.joinToString(","))
            }
            val activeCode = prefs.dictate.activeInputLanguage.get()
            if (
                activeCode.isBlank() ||
                activeCode == DictateLanguages.DETECT ||
                activeCode == "en" ||
                activeCode !in selectedCodes
            ) {
                prefs.dictate.activeInputLanguage.set("zh-TW")
            }
            prefs.internal.trilingualTraditionalDictationDefaultMigrated.set(true)
        }

        // V61: auto-detect is now genuinely multilingual and the final local script guard converts
        // Chinese output to Traditional independently of the selected keyboard/profile. Restore users
        // whom V60 moved from detect to its zh-TW workaround; preserve every other explicit choice.
        if (!prefs.internal.trilingualTrueAutoDetectMigrated.get()) {
            val selectedCodes = DictateLanguages.parseSelection(prefs.dictate.inputLanguages.get())
                .map { it.code }
                .toMutableList()
            if (DictateLanguages.DETECT !in selectedCodes) {
                selectedCodes.add(0, DictateLanguages.DETECT)
                prefs.dictate.inputLanguages.set(selectedCodes.joinToString(","))
            }
            if (prefs.dictate.activeInputLanguage.get() == "zh-TW") {
                prefs.dictate.activeInputLanguage.set(DictateLanguages.DETECT)
            }
            prefs.internal.trilingualTrueAutoDetectMigrated.set(true)
        }

        // v188: gpt-transcribe is told which languages to expect. Add the three this keyboard
        // types, once: whatever is unticked in the settings afterwards stays unticked.
        if (!prefs.internal.trilingualSpokenLanguagesMigrated.get()) {
            prefs.dictate.inputLanguages.set(DictateLanguages.withSpoken(prefs.dictate.inputLanguages.get()))
            prefs.internal.trilingualSpokenLanguagesMigrated.set(true)
        }

        // v190: the globe on the recording bar is gone, and with it the way back from a language it was set to by a
        // stray tap. Listen for all of them again, once. A language chosen in the settings afterwards stays.
        if (!prefs.internal.trilingualAllLanguagesAgainMigrated.get()) {
            FlightLog.note("languages-reset", "was" to prefs.dictate.activeInputLanguage.get())
            prefs.dictate.inputLanguages.set(DictateLanguages.withDetect(prefs.dictate.inputLanguages.get()))
            prefs.dictate.activeInputLanguage.set(DictateLanguages.DETECT)
            prefs.internal.trilingualAllLanguagesAgainMigrated.set(true)
        }

        // V60: direct language buttons already live in the upper toolbar, so the spacebar is now a
        // dedicated cursor trackpad. Force the two horizontal directions once for existing installs and
        // remove the old long-press input-method picker; all three remain editable gesture preferences.
        if (!prefs.internal.trilingualSpacebarCursorMigrated.get()) {
            prefs.gestures.spaceBarSwipeLeft.set(SwipeAction.MOVE_CURSOR_LEFT)
            prefs.gestures.spaceBarSwipeRight.set(SwipeAction.MOVE_CURSOR_RIGHT)
            if (prefs.gestures.spaceBarLongPress.get() == SwipeAction.SHOW_INPUT_METHOD_PICKER) {
                prefs.gestures.spaceBarLongPress.set(SwipeAction.NO_ACTION)
            }
            prefs.internal.trilingualSpacebarCursorMigrated.set(true)
        }
    }
}
