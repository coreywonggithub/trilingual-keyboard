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

package dev.patrickgold.florisboard.ime.nlp

import android.content.Context
import android.os.Looper
import android.util.Log
import android.util.LruCache
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.clipboardManager
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.clipboard.provider.ClipboardItem
import dev.patrickgold.florisboard.ime.clipboard.provider.ItemType
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.core.InputProfile
import dev.patrickgold.florisboard.ime.editor.EditorContent
import dev.patrickgold.florisboard.ime.editor.EditorRange
import dev.patrickgold.florisboard.ime.media.emoji.EmojiSuggestionProvider
import dev.patrickgold.florisboard.ime.nlp.han.HanShapeBasedLanguageProvider
import dev.patrickgold.florisboard.ime.nlp.latin.LatinLanguageProvider
import dev.patrickgold.florisboard.ime.text.keyboard.TypingTelemetry
import dev.patrickgold.florisboard.ime.nlp.pinyin.TrilingualPinyinProvider
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.lib.util.NetworkUtils
import dev.patrickgold.florisboard.subtypeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.florisboard.lib.kotlin.guardedByLock
import org.florisboard.lib.kotlin.collectLatestIn
import java.util.concurrent.atomic.AtomicLong
import kotlin.properties.Delegates

private const val BLANK_STR_PATTERN = "^\\s*$"

class NlpManager(context: Context) {
    private val blankStrRegex = Regex(BLANK_STR_PATTERN)

    private val prefs by FlorisPreferenceStore
    private val clipboardManager by context.clipboardManager()
    private val editorInstance by context.editorInstance()
    private val keyboardManager by context.keyboardManager()
    private val subtypeManager by context.subtypeManager()

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val clipboardSuggestionProvider = ClipboardSuggestionProvider(context)
    private val emojiSuggestionProvider = EmojiSuggestionProvider(context)
    private val providers = guardedByLock {
        mapOf(
            LatinLanguageProvider.ProviderId to ProviderInstanceWrapper(LatinLanguageProvider(context)),
            HanShapeBasedLanguageProvider.ProviderId to ProviderInstanceWrapper(HanShapeBasedLanguageProvider(context)),
            TrilingualPinyinProvider.ProviderId to ProviderInstanceWrapper(TrilingualPinyinProvider(context)),
        )
    }
    // lock unnecessary because values constant
    private val providersForceSuggestionOn = mutableMapOf<String, Boolean>()
    // Keeps successive preloads one at a time, as holding the providers lock across them used to.
    private val preloadGuard = Mutex()

    private data class InternalSuggestions(
        val requestedAt: Long,
        val composingText: String,
        val candidates: List<SuggestionCandidate>,
    )

    private val internalSuggestionsGuard = Mutex()
    private val suggestionRequestSequence = AtomicLong(0L)
    private var internalSuggestions by Delegates.observable(
        InternalSuggestions(0L, "", emptyList()),
    ) { _, _, _ ->
        scope.launch { assembleCandidates() }
    }

    private val _activeCandidatesFlow = MutableStateFlow(listOf<SuggestionCandidate>())
    val activeCandidatesFlow = _activeCandidatesFlow.asStateFlow()
    inline var activeCandidates
        get() = activeCandidatesFlow.value
        private set(v) {
            _activeCandidatesFlow.value = v
        }
    @Volatile
    private var activeCandidateComposingText = ""

    val debugOverlaySuggestionsInfos = LruCache<Long, Pair<String, SpellingResult>>(10)
    var debugOverlayVersion = MutableStateFlow(0)

    init {
        clipboardManager.primaryClipFlow.collectLatestIn(scope) {
            assembleCandidates()
        }
        prefs.suggestion.enabled.asFlow().collectLatestIn(scope) {
            assembleCandidates()
        }
        prefs.clipboard.suggestionEnabled.asFlow().collectLatestIn(scope) {
            assembleCandidates()
        }
        prefs.emoji.suggestionEnabled.asFlow().collectLatestIn(scope) {
            assembleCandidates()
        }
        subtypeManager.activeSubtypeFlow.collectLatestIn(scope) { subtype ->
            preload(subtype)
        }
    }

    /**
     * Gets the punctuation rule from the currently active subtype and returns it. Falls back to a default one if the
     * subtype does not exist or defines an invalid punctuation rule.
     *
     * @return The punctuation rule or a fallback.
     */
    fun getActivePunctuationRule(): PunctuationRule {
        return getPunctuationRule(subtypeManager.activeSubtype)
    }

    /**
     * Gets the punctuation rule from the given subtype and returns it. Falls back to a default one if the subtype does
     * not exist or defines an invalid punctuation rule.
     *
     * @return The punctuation rule or a fallback.
     */
    fun getPunctuationRule(subtype: Subtype): PunctuationRule {
        return keyboardManager.resources.punctuationRules.value[subtype.punctuationRule] ?: PunctuationRule.Fallback
    }

    private suspend fun getSpellingProvider(subtype: Subtype): SpellingProvider {
        val wrapper = providers.withLock { it[subtype.nlpProviders.spelling] } ?: return FallbackNlpProvider
        wrapper.createIfNecessaryNotingWait()
        return wrapper.provider as? SpellingProvider ?: FallbackNlpProvider
    }

    private suspend fun getSuggestionProvider(subtype: Subtype): SuggestionProvider {
        val wrapper = providers.withLock { it[subtype.nlpProviders.suggestion] } ?: return FallbackNlpProvider
        wrapper.createIfNecessaryNotingWait()
        return wrapper.provider as? SuggestionProvider ?: FallbackNlpProvider
    }

    /**
     * The suggestion provider for [subtype] and whether it has finished loading, without waiting for it: for
     * callers on the main thread, which must not stall the keys while the dictionaries load.
     */
    private suspend fun peekSuggestionProvider(subtype: Subtype): Pair<SuggestionProvider, Boolean> {
        val wrapper = providers.withLock { it[subtype.nlpProviders.suggestion] } ?: return FallbackNlpProvider to true
        val provider = wrapper.provider as? SuggestionProvider ?: return FallbackNlpProvider to true
        return provider to wrapper.isAlive
    }

    fun preload(subtype: Subtype) {
        scope.launch {
            emojiSuggestionProvider.preload(subtype)
            // Look the wrappers up under the providers lock, but load them outside it. Building the Chinese
            // engine takes seconds on a cold start, and the key path takes the same lock (getSuggestionProvider,
            // via determineLocalComposing inside runBlocking on the main thread): holding it here froze the
            // first key presses until every dictionary was built.
            val wrappers = providers.withLock { providers ->
                buildList {
                    subtype.nlpProviders.forEach { _, providerId -> providers[providerId]?.let { add(it) } }
                }
            }.distinct()
            preloadGuard.withLock {
                for (wrapper in wrappers) {
                    val start = System.nanoTime()
                    wrapper.createIfNecessary()
                    wrapper.preload(subtype)
                    Log.i(STARTUP_LOG_TAG, "${wrapper.provider.providerId} ready in ${elapsedMs(start)} ms")
                }
            }
        }
    }

    /**
     * Spell wrapper helper which calls the spelling provider and returns the result. Coroutine management must be done
     * by the source spell checker service.
     */
    suspend fun spell(
        subtype: Subtype,
        word: String,
        precedingWords: List<String>,
        followingWords: List<String>,
        maxSuggestionCount: Int,
    ): SpellingResult {
        return getSpellingProvider(subtype).spell(
            subtype = subtype,
            word = word,
            precedingWords = precedingWords,
            followingWords = followingWords,
            maxSuggestionCount = maxSuggestionCount,
            allowPossiblyOffensive = true,
            isPrivateSession = keyboardManager.activeState.isIncognitoMode,
        )
    }

    suspend fun determineLocalComposing(
        textBeforeSelection: CharSequence, breakIterators: BreakIteratorGroup, localLastCommitPosition: Int
    ): EditorRange {
        val subtype = subtypeManager.activeSubtype
        // Runs for every edit, inside runBlocking on the main thread. A provider whose composing rule needs
        // none of its loaded data (Latin, the trilingual engine) answers at once, even while still loading.
        val (provider, loaded) = peekSuggestionProvider(subtype)
        val ready = if (loaded || provider.determinesComposingWithoutLoading) provider else getSuggestionProvider(subtype)
        return ready.determineLocalComposing(subtype, textBeforeSelection, breakIterators, localLastCommitPosition)
    }

    fun providerForcesSuggestionOn(subtype: Subtype): Boolean {
        // Using a cache because I have no idea how fast the runBlocking is
        return providersForceSuggestionOn.getOrPut(subtype.nlpProviders.suggestion) {
            runBlocking {
                // A constant of the provider class: no need to wait for it to load.
                peekSuggestionProvider(subtype).first.forcesSuggestionOn
            }
        }
    }

    fun isSuggestionOn(): Boolean =
        prefs.suggestion.enabled.get()
            || prefs.emoji.suggestionEnabled.get()
            || providerForcesSuggestionOn(subtypeManager.activeSubtype)

    // Set by a glide-typing commit: the word commit itself triggers one resetSuggestions → suggest() that
    // would immediately wipe the just-shown glide alternatives. This one-shot flag makes that next suggest()
    // a no-op so the alternatives stay in the strip until the user's next input (issue #127).
    @Volatile
    private var holdNextSuggest = false

    fun suggest(subtype: Subtype, content: EditorContent) {
        if (holdNextSuggest) {
            holdNextSuggest = false
            return
        }
        val reqTime = suggestionRequestSequence.incrementAndGet()
        scope.launch {
            val emojiSuggestions = when {
                prefs.emoji.suggestionEnabled.get() -> {
                    emojiSuggestionProvider.suggest(
                        subtype = subtype,
                        content = content,
                        maxCandidateCount = prefs.emoji.suggestionCandidateMaxCount.get(),
                        allowPossiblyOffensive = true,
                        isPrivateSession = keyboardManager.activeState.isIncognitoMode,
                    )
                }
                else -> emptyList()
            }
            val suggestions = when {
                emojiSuggestions.isNotEmpty() && prefs.emoji.suggestionType.get().prefix.isNotEmpty() -> {
                    emptyList()
                }
                else -> {
                    getSuggestionProvider(subtype).suggest(
                        subtype = subtype,
                        content = content,
                        // Chinese needs enough results for the full-width row and expandable grid.
                        // Latin stays deliberately compact so its Smartbar behaviour is unchanged.
                        maxCandidateCount = if (InputProfile.from(subtype)?.usesChineseConversion == true) 80 else 8,
                        allowPossiblyOffensive = true,
                        isPrivateSession = keyboardManager.activeState.isIncognitoMode,
                    )
                }
            }
            internalSuggestionsGuard.withLock {
                if (internalSuggestions.requestedAt < reqTime) {
                    internalSuggestions = InternalSuggestions(
                        requestedAt = reqTime,
                        composingText = content.composingText,
                        candidates = buildList {
                            addAll(emojiSuggestions)
                            addAll(suggestions)
                        },
                    )
                }
            }
        }
    }

    fun suggestDirectly(suggestions: List<SuggestionCandidate>, holdNext: Boolean = false) {
        val reqTime = suggestionRequestSequence.incrementAndGet()
        holdNextSuggest = holdNext
        runBlocking {
            internalSuggestions = InternalSuggestions(
                requestedAt = reqTime,
                composingText = editorInstance.activeContent.composingText,
                candidates = suggestions,
            )
        }
    }

    fun clearSuggestions() {
        val reqTime = suggestionRequestSequence.incrementAndGet()
        runBlocking {
            internalSuggestions = InternalSuggestions(reqTime, "", emptyList())
        }
    }

    fun getAutoCommitCandidate(): SuggestionCandidate? {
        return activeCandidates.firstOrNull { it.isEligibleForAutoCommit }
    }

    /**
     * Returns the already-rendered auto-commit candidate, or performs one final provider lookup when
     * rapid typing reaches a separator before the asynchronous Smartbar request has completed. The
     * fallback runs off the IME thread; runBlocking only holds the separator event until that bounded
     * local dictionary lookup returns, preventing a stale candidate strip from silently losing a fix.
     */
    fun getAutoCommitCandidateFor(subtype: Subtype, content: EditorContent): SuggestionCandidate? {
        if (activeCandidateComposingText == content.composingText) {
            getAutoCommitCandidate()?.let { return it }
        }
        if (content.composingText.isEmpty()) return null
        if (InputProfile.from(subtype) == InputProfile.ENGLISH &&
            (!prefs.suggestion.enabled.get() || !prefs.suggestion.autoCorrect.get())) {
            return null
        }
        // Outside Chinese, never hold a separator for a dictionary still loading: the word just goes
        // uncorrected. Chinese waits, because the separator commits the conversion itself.
        if (InputProfile.from(subtype)?.usesChineseConversion != true &&
            !runBlocking { peekSuggestionProvider(subtype).second }) {
            return null
        }
        return runBlocking {
            withContext(Dispatchers.Default) {
                getSuggestionProvider(subtype).suggest(
                    subtype = subtype,
                    content = content,
                    maxCandidateCount = if (InputProfile.from(subtype)?.usesChineseConversion == true) 80 else 8,
                    allowPossiblyOffensive = true,
                    isPrivateSession = keyboardManager.activeState.isIncognitoMode,
                ).firstOrNull { it.isEligibleForAutoCommit }
            }
        }
    }

    fun removeSuggestion(subtype: Subtype, candidate: SuggestionCandidate): Boolean {
        return runBlocking { candidate.sourceProvider?.removeSuggestion(subtype, candidate) == true }.also { result ->
            if (result) {
                scope.launch {
                    // Need to re-trigger the suggestions algorithm
                    if (candidate is ClipboardSuggestionCandidate) {
                        assembleCandidates()
                    } else {
                        suggest(subtypeManager.activeSubtype, editorInstance.activeContent)
                    }
                }
            }
        }
    }

    fun getListOfWords(subtype: Subtype): List<String> {
        return runBlocking { getSuggestionProvider(subtype).getListOfWords(subtype) }
    }

    /**
     * The glide word list, or null while the provider is still loading. Glide asks for it while the keyboard
     * composes on the main thread, so it must not wait; the caller asks again on a later layout pass.
     */
    fun getListOfWordsIfLoaded(subtype: Subtype): List<String>? = runBlocking {
        val (provider, loaded) = peekSuggestionProvider(subtype)
        if (loaded) provider.getListOfWords(subtype) else null
    }

    fun getFrequencyForWord(subtype: Subtype, word: String): Double {
        return runBlocking { getSuggestionProvider(subtype).getFrequencyForWord(subtype, word) }
    }

    private fun assembleCandidates() {
        runBlocking {
            var composingText = ""
            val candidates = when {
                isSuggestionOn() -> {
                    clipboardSuggestionProvider.suggest(
                        subtype = Subtype.DEFAULT,
                        content = editorInstance.activeContent,
                        maxCandidateCount = 8,
                        allowPossiblyOffensive = true,
                        isPrivateSession = keyboardManager.activeState.isIncognitoMode,
                    ).ifEmpty {
                        buildList {
                            internalSuggestionsGuard.withLock {
                                composingText = internalSuggestions.composingText
                                addAll(internalSuggestions.candidates)
                            }
                        }
                    }
                }
                else -> emptyList()
            }
            activeCandidates = candidates
            TypingTelemetry.candidateRow(
                composingText,
                candidates.map { it.text.toString() },
                InputProfile.from(subtypeManager.activeSubtype)?.name.orEmpty(),
            )
            activeCandidateComposingText = composingText
            autoExpandCollapseSmartbarActions(candidates, NlpInlineAutofill.suggestions.value)
        }
    }

    fun autoExpandCollapseSmartbarActions(list1: List<*>?, list2: List<*>?) {
        if (!prefs.smartbar.enabled.get()) {// || !prefs.smartbar.sharedActionsAutoExpandCollapse.get()) {
            return
        }
        // TODO: this is a mess and needs to be cleaned up in v0.5 with the NLP development
        /*if (keyboardManager.inputEventDispatcher.isRepeatableCodeLastDown()
            && !keyboardManager.inputEventDispatcher.isPressed(KeyCode.DELETE)
            && !keyboardManager.inputEventDispatcher.isPressed(KeyCode.FORWARD_DELETE)
            || keyboardManager.activeState.isActionsOverflowVisible
        ) {
            return // We do not auto switch if a repeatable action key was last pressed or if the actions overflow
                   // menu is visible to prevent annoying UI changes
        }*/
        val isSelection = editorInstance.activeContent.selection.isSelectionMode
        val isExpanded = list1.isNullOrEmpty() && list2.isNullOrEmpty() || isSelection
        // Only write when the expanded state actually changes. This runs on every keystroke (via
        // assembleCandidates); the state usually stays the same while typing a word, so the guard avoids
        // two redundant pref writes per character that would otherwise bounce the Smartbar flows into a
        // recomposition (and schedule a datastore persist) each time — a contributor to the typing jank.
        if (prefs.smartbar.sharedActionsExpanded.get() != isExpanded) {
            scope.launch {
                prefs.smartbar.sharedActionsExpandWithAnimation.set(false)
                prefs.smartbar.sharedActionsExpanded.set(isExpanded)
            }
        }
    }

    fun addToDebugOverlay(word: String, info: SpellingResult) {
        debugOverlaySuggestionsInfos.put(System.currentTimeMillis(), word to info)
        debugOverlayVersion.update { it + 1 }
    }

    fun clearDebugOverlay() {
        debugOverlaySuggestionsInfos.evictAll()
        debugOverlayVersion.update { it + 1 }
    }

    private class ProviderInstanceWrapper(val provider: NlpProvider) {
        private val lifecycleGuard = Mutex()
        @Volatile
        private var isInstanceAlive = false

        /** True once [create][NlpProvider.create] has finished. */
        val isAlive: Boolean
            get() = isInstanceAlive

        /** [createIfNecessary], logging how long the main thread waited for it, if it had to. */
        suspend fun createIfNecessaryNotingWait() {
            if (isInstanceAlive) return
            val start = System.nanoTime()
            createIfNecessary()
            if (Looper.myLooper() == Looper.getMainLooper()) {
                Log.w(STARTUP_LOG_TAG, "main thread waited ${elapsedMs(start)} ms for ${provider.providerId}")
            }
        }

        suspend fun createIfNecessary() = lifecycleGuard.withLock {
            // Mark alive only after creation succeeds. A concurrent first suggestion now waits for the
            // lexicon load instead of observing the old premature `true` flag and an empty provider.
            if (!isInstanceAlive) {
                provider.create()
                isInstanceAlive = true
            }
        }

        suspend fun preload(subtype: Subtype) {
            provider.preload(subtype)
        }

        suspend fun destroyIfNecessary() = lifecycleGuard.withLock {
            if (isInstanceAlive) {
                provider.destroy()
                isInstanceAlive = false
            }
        }
    }

    inner class ClipboardSuggestionProvider internal constructor(private val context: Context) : SuggestionProvider {
        private var lastClipboardItemId: Long = -1

        override val providerId = "org.florisboard.nlp.providers.clipboard"

        override suspend fun create() {
            // Do nothing
        }

        override suspend fun preload(subtype: Subtype) {
            // Do nothing
        }

        override suspend fun suggest(
            subtype: Subtype,
            content: EditorContent,
            maxCandidateCount: Int,
            allowPossiblyOffensive: Boolean,
            isPrivateSession: Boolean,
        ): List<SuggestionCandidate> {
            // Check if enabled
            if (!prefs.clipboard.suggestionEnabled.get()) return emptyList()

            val currentItem = validateClipboardItem(clipboardManager.primaryClip, lastClipboardItemId, content.text)
                ?: return emptyList()

            return buildList {
                val now = System.currentTimeMillis()
                if ((now - currentItem.creationTimestampMs) < prefs.clipboard.suggestionTimeout.get() * 1000) {
                    add(ClipboardSuggestionCandidate(currentItem, sourceProvider = this@ClipboardSuggestionProvider, context = context))
                    if (currentItem.isSensitive) {
                        return@buildList
                    }
                    if (currentItem.type == ItemType.TEXT) {
                        val text = currentItem.stringRepresentation()
                        val matches = buildList {
                            addAll(NetworkUtils.getEmailAddresses(text))
                            addAll(NetworkUtils.getUrls(text))
                            addAll(NetworkUtils.getPhoneNumbers(text))
                        }
                        matches.forEachIndexed { i, match ->
                            val isUniqueMatch = matches.subList(0, i).all { prevMatch ->
                                prevMatch.value != match.value && prevMatch.range.intersect(match.range).isEmpty()
                            }
                            if (match.value != text && isUniqueMatch) {
                                add(ClipboardSuggestionCandidate(
                                    clipboardItem = currentItem.copy(
                                        // TODO: adjust regex of phone number so we don't need to manually strip the
                                        //  parentheses from the match results
                                        text = if (match.value.startsWith("(") && match.value.endsWith(")")) {
                                            match.value.substring(1, match.value.length - 1)
                                        } else {
                                            match.value
                                        }
                                    ),
                                    sourceProvider = this@ClipboardSuggestionProvider,
                                    context = context,
                                ))
                            }
                        }
                    }
                }
            }
        }

        override suspend fun notifySuggestionAccepted(subtype: Subtype, candidate: SuggestionCandidate) {
            if (candidate is ClipboardSuggestionCandidate) {
                lastClipboardItemId = candidate.clipboardItem.id
            }
        }

        override suspend fun notifySuggestionReverted(subtype: Subtype, candidate: SuggestionCandidate) {
            // Do nothing
        }

        override suspend fun removeSuggestion(subtype: Subtype, candidate: SuggestionCandidate): Boolean {
            if (candidate is ClipboardSuggestionCandidate) {
                lastClipboardItemId = candidate.clipboardItem.id
                return true
            }
            return false
        }

        override suspend fun getListOfWords(subtype: Subtype): List<String> {
            return emptyList()
        }

        override suspend fun getFrequencyForWord(subtype: Subtype, word: String): Double {
            return 0.0
        }

        override suspend fun destroy() {
            // Do nothing
        }

        private fun validateClipboardItem(currentItem: ClipboardItem?, lastItemId: Long, contentText: String) =
            currentItem?.takeIf {
                // Check if already used
                it.id != lastItemId
                    // Check if content is empty
                    && contentText.isBlank()
                    // Check if clipboard content has any valid characters
                    && !currentItem.text.isNullOrBlank()
                    && !blankStrRegex.matches(currentItem.text)
            }
    }
}

/** Logcat tag for keyboard start-up timings: `adb logcat -s KbStartup`. */
internal const val STARTUP_LOG_TAG = "KbStartup"

internal fun elapsedMs(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000
