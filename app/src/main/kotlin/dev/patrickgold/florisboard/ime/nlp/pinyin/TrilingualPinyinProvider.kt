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

package dev.patrickgold.florisboard.ime.nlp.pinyin

import android.content.Context
import android.icu.text.BreakIterator
import android.util.Log
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.core.InputProfile
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.editor.EditorContent
import dev.patrickgold.florisboard.ime.editor.EditorRange
import dev.patrickgold.florisboard.ime.nlp.BreakIteratorGroup
import dev.patrickgold.florisboard.ime.nlp.PartiallyCommittingSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.SpellingProvider
import dev.patrickgold.florisboard.ime.nlp.SpellingResult
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.STARTUP_LOG_TAG
import dev.patrickgold.florisboard.ime.nlp.SuggestionProvider
import dev.patrickgold.florisboard.ime.nlp.WordSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.elapsedMs
import dev.patrickgold.florisboard.ime.text.keyboard.AdaptiveTouchModel
import dev.patrickgold.florisboard.ime.text.keyboard.TypingTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ln

/**
 * Local conversion backend for the fork's Mandarin, Cantonese, and Zhuyin profiles.
 *
 * Mandarin and Cantonese accept lowercase, toneless Hanyu Pinyin. Zhuyin accepts the standard
 * Taiwanese Daqian layout and bridges complete syllables into the same large Traditional lexicon.
 * 國 and 注 share one Mandarin learning namespace; 粵 remains isolated.
 */
class TrilingualPinyinProvider(private val context: Context) : SpellingProvider, SuggestionProvider {
    companion object {
        const val ProviderId = "app.trilingualkeyboard.nlp.pinyin"

        internal const val MANDARIN_ASSET = "ime/trilingual/mandarin_pinyin.tsv"
        internal const val CANTONESE_ASSET = "ime/trilingual/cantonese_hanyu_pinyin.tsv"
        internal const val CANTONESE_CORE_ASSET = "ime/trilingual/cantonese_core_characters.tsv"
        internal const val ZHUYIN_ASSET = "ime/trilingual/zhuyin_syllables.tsv"
        internal const val TAIWAN_RANKED_ASSET = "ime/trilingual/mcbopomofo_ranked_traditional.tsv"
        internal const val TERRA_PINYIN_ASSET = "ime/rime/terra_pinyin.dict.yaml"
        internal const val MODERN_TRADITIONAL_ASSET = "ime/rime/cc_cedict_modern_traditional.dict.yaml"
        private const val PERSONAL_PHRASE_WEIGHT = 1000

        /**
         * Weight for Terra Pinyin rows, which carry no frequency of their own. Low enough to sit below
         * every frequency-ranked source, high enough that a Terra-only reading is still reachable.
         */
        private const val TERRA_UNRANKED_WEIGHT = 200

        /** Median weight across the 261,786 frequency-ranked entries; librime's best answer ties it. */
        private const val RIME_TOP_WEIGHT = 695
        private const val RIME_FLOOR_WEIGHT = 450


        private const val FULL_CANDIDATES_BEFORE_CHARACTERS = 8
        // Single-character candidates generated for the first syllable of a multi-syllable input. Dense
        // syllables have far more homophones than any small cap: `shi` alone has 105 characters, so a
        // mid-ranked one like 世 (#16) was never generated and could not be reached even by expanding the bar
        // (only phrases appeared past the cut). Gboard/Apple don't cap — their expanded grid scrolls through
        // ALL homophones. We approximate that: 50 covers effectively every character in real use (rank >50
        // are archaic/variant forms), and it only fills the scrollable expanded grid — the collapsed strip
        // still shows just the top few. Per-user learning then floats picked characters toward the front.
        // Multi-character prefix words offered as partials. Small on purpose — these lead the partial
        // lane, and burying the first-syllable characters behind a wall of words would undo the
        // progressive-teaching chain that only starts on a character pick.
        private const val PREFIX_WORD_CANDIDATES = 8
        private const val INITIAL_CHARACTER_CANDIDATES = 50

        // Reserved slots for single characters of the EXACT typed syllable, so a rare character isn't buried
        // under the hundreds of common words that share its sound (see charactersForExactSyllable). >= the
        // deepest character anyone realistically wants; 跣 sits at #44 of the `xian` characters.
        private const val EXACT_SYLLABLE_CHARACTERS = 60

        // English/Latin inside Chinese input: common tech/brand/abbreviation terms surfaced as candidates so
        // things Chinese can't express (GPU, macOS, Nvidia…) are typeable mid-pinyin. The raw typed text is
        // always offered too (see buildLatinCandidates), Gboard-style, so anything can be committed verbatim.
        private val COMMON_LATIN_TERMS = listOf(
            "GPU", "CPU", "AI", "API", "SDK", "URL", "OK", "PDF", "USB", "HDMI", "Wi-Fi", "RAM", "SSD",
            "macOS", "iOS", "iPadOS", "watchOS", "iPhone", "iPad", "MacBook", "AirPods", "App",
            "CEO", "CFO", "DNA", "CIA", "FBI", "NASA", "UK", "US", "EU", "HK", "MTR", "MRT",
            "Nvidia", "AMD", "Intel", "Apple", "Google", "Microsoft", "Samsung", "Sony", "Tesla",
            "LV", "Gucci", "Chanel", "Nike", "Adidas", "Uniqlo", "Shein", "Muji", "Garmin", "Rolex",
            "Toyota", "Honda", "Mazda", "Lexus", "Mercedes", "BMW", "Audi", "Porsche",
            "Starbucks", "McDonald", "KFC", "Netflix", "YouTube", "Instagram", "TikTok", "WhatsApp",
            "ChatGPT", "OpenAI", "Claude", "Qwen", "DeepSeek", "Tailscale", "GitHub", "Linux", "Ubuntu",
            // Brand stems — the model-number space (iPhone 17 Pro Max, RTX 5090…) is typed piece by piece,
            // so protecting the stems here (and in en.json) is enough; the numbers pass through untouched.
            "iPhone", "iPad", "MacBook", "AirPods", "Galaxy", "Pixel", "Xperia", "Xiaomi", "Huawei",
            "RTX", "GTX", "Ryzen", "Radeon", "Snapdragon", "ThinkPad", "PlayStation", "Xbox", "Switch",
            "ATH", "Bose", "Sonos", "GoPro", "Tesla", "Toyota", "Kindle", "Garmin", "Dyson", "Spotify",
            // E-commerce and logistics terms.
            "3PL", "4PL", "SKU", "MOQ", "D2C", "B2B", "B2C", "FBA",
        )
    }

    override val providerId: String = ProviderId
    private val prefs by FlorisPreferenceStore

    @Volatile
    private var lexicons: Map<InputProfile, PinyinLexicon> = emptyMap()
    private lateinit var zhuyinCodec: ZhuyinCodec

    private val learning by lazy {
        context.getSharedPreferences(PersonalPhrases.LEARNING_PREFS, Context.MODE_PRIVATE)
    }
    private val contextModel by lazy { ChineseContextModel(context) }
    private val nativeRime by lazy { NativeRimeEngine(context) }

    private var appliedLearningRevision = -1L

    private data class TeachingSession(
        val originalCode: String,
        val expectedCode: String,
        val accumulatedText: String,
    )

    private data class LookupQuery(
        val inputCode: String,
        val pinyin: String,
        val zhuyin: ZhuyinDecoding? = null,
    )

    private val teachingLock = Any()
    private val teachingSessions = mutableMapOf<InputProfile, TeachingSession>()

    override suspend fun create() = withContext<Unit>(Dispatchers.IO) {
        // Timed phase by phase into logcat (`adb logcat -s KbStartup`): this runs on every cold start of the
        // keyboard process, and until v177 the first key presses waited for all of it.
        val createStart = System.nanoTime()
        // Terra supplies rare Traditional characters; CC-CEDICT plus Rime Essay frequencies supplies
        // modern, frequency-ranked phrases. Each profile then overlays its curated entries and learns in
        // a separate namespace. These remain native Rime dictionaries, so the data investment carries
        // forward when librime replaces this bridge.
        // Terra Pinyin rows carry NO weight column — `駢枝\tpian2 qi2`, and that is the whole line. Every
        // one of its ~94k entries therefore took the 500 default, which put a Zhuangzi-era obscurity on
        // the same footing as ordinary vocabulary and above anything a real frequency source ranked below
        // 500. Typing `pianqiande` returned 駢枝安得 ahead of 騙錢的 for exactly that reason: 駢枝 at the
        // default 500 outscored 騙錢 at its earned 679, because the parse score multiplies weight by text
        // length and a two-character rarity beats a one-character commonplace.
        //
        // Terra is a PRONUNCIATION dictionary, not a frequency one. It exists for coverage — rare
        // characters and readings nothing else has — so its rows must stay reachable while never
        // outranking an entry that carries measured frequency. An entry with no evidence should not
        // outrank one with evidence.
        val sharedSeed = context.assets.open(TERRA_PINYIN_ASSET).bufferedReader()
            .use { PinyinLexicon.parseRime(it, defaultWeight = TERRA_UNRANKED_WEIGHT) }
        // Rime Essay is the verified frequency source. Give it a modest confidence bonus, while capping
        // non-curated AI-overlay rows so synthetic phrases cannot outrank ordinary words such as 輸入/中文.
        val modernTraditional = context.assets.open(MODERN_TRADITIONAL_ASSET).bufferedReader()
            .use(PinyinLexicon::parseRime)
            .withFrequencyConfidenceBonus()
        val taiwanRanked = loadLexicon(TAIWAN_RANKED_ASSET)
        zhuyinCodec = context.assets.open(ZHUYIN_ASSET).bufferedReader().use(ZhuyinCodec::parse)
        val parseMs = elapsedMs(createStart)
        // ㄅㄚ is `ba`; the notation differs, the sound does not. 注 shares the Mandarin lexicon already,
        // so the syllable table borrows its frequencies rather than counting every syllable as 1.0.
        var phaseStart = System.nanoTime()
        val mandarin = PinyinLexicon.merge(
            sharedSeed,
            modernTraditional,
            taiwanRanked,
            loadLexicon(MANDARIN_ASSET).withGeneratedOverlayCap(),
        )
        val mandarinMs = elapsedMs(phaseStart)
        phaseStart = System.nanoTime()
        val cantonese = PinyinLexicon.assembleCantonese(
            sharedSeed,
            modernTraditional,
            loadLexicon(CANTONESE_ASSET),
            loadLexicon(CANTONESE_CORE_ASSET),
        )
        val cantoneseMs = elapsedMs(phaseStart)
        phaseStart = System.nanoTime()
        // Use a separate mutable index for thread safety, but read the same 國/注 personal store.
        val zhuyin = PinyinLexicon.merge(
            sharedSeed,
            modernTraditional,
            taiwanRanked,
            loadLexicon(MANDARIN_ASSET).withGeneratedOverlayCap(),
        )
        val zhuyinMs = elapsedMs(phaseStart)
        val loadedLexicons = mapOf(
            InputProfile.MANDARIN to mandarin,
            InputProfile.CANTONESE to cantonese,
            InputProfile.ZHUYIN to zhuyin,
        )
        phaseStart = System.nanoTime()
        loadedLexicons.forEach { (profile, lexicon) ->
            loadPersonalPhrases(profile).forEach(lexicon::addDynamicEntry)
        }
        lexicons = loadedLexicons
        // Runs after the lexicons exist and after every overlay/dynamic entry is in, so the syllable
        // weights reflect the same vocabulary 注 actually searches. 注 shares the Mandarin index.
        loadedLexicons[InputProfile.ZHUYIN]?.let { zhuyin ->
            zhuyinCodec.attachWeights(zhuyin::bestPrefixWeight)
        }
        appliedLearningRevision = PersonalPhrases.revision.get()
        val personalMs = elapsedMs(phaseStart)
        phaseStart = System.nanoTime()
        // Native Rime augments the deterministic Kotlin index with sentence composition and its own
        // persistent user dictionary. A missing/unsupported native library is deliberately non-fatal:
        // the fully offline Kotlin engine remains available on every device and in JVM tests.
        nativeRime.initialize()
        runCatching {
            Log.i(
                STARTUP_LOG_TAG,
                "pinyin engine: parse $parseMs ms, 國 $mandarinMs ms, 粵 $cantoneseMs ms, 注 $zhuyinMs ms, " +
                    "personal $personalMs ms, rime ${elapsedMs(phaseStart)} ms, total ${elapsedMs(createStart)} ms",
            )
        }
    }

    private fun loadLexicon(assetPath: String): PinyinLexicon =
        context.assets.open(assetPath).bufferedReader().use(PinyinLexicon::parse)

    override suspend fun preload(subtype: Subtype) = Unit

    override suspend fun suggest(
        subtype: Subtype,
        content: EditorContent,
        maxCandidateCount: Int,
        allowPossiblyOffensive: Boolean,
        isPrivateSession: Boolean,
    ): List<SuggestionCandidate> {
        refreshPersonalPhrasesIfNeeded()
        // Always clear a stale distribution before publishing the active Chinese profile's next-key model.
        AdaptiveTouchModel.clear()
        val profile = InputProfile.from(subtype) ?: return emptyList()
        val lexicon = lexicons[profile] ?: return emptyList()
        val rawInput = content.composingText.toString()
        val precedingContext = contextModel.precedingContext(content.textBeforeSelection, rawInput)
        val queries = when (profile) {
            InputProfile.ZHUYIN -> zhuyinCodec.decodeWithTypoCorrection(rawInput).map {
                LookupQuery(inputCode = rawInput, pinyin = it.pinyin, zhuyin = it)
            }
            else -> normalizePinyin(rawInput).takeIf(String::isNotEmpty)?.let {
                listOf(LookupQuery(inputCode = it, pinyin = it))
            }.orEmpty()
        }
        // English/Latin candidates (raw commit + common terms) for typing GPU/CIA/macOS mid-pinyin. Never
        // auto-committed, so Chinese stays the default; appended after any Chinese candidates below.
        val latinCandidates = if (profile != InputProfile.ZHUYIN && rawInput.any { it in 'a'..'z' || it in 'A'..'Z' }) {
            buildLatinCandidates(rawInput)
        } else {
            emptyList()
        }
        // Use the active spelling system to assist only borderline taps. 國/粵 derive their next Latin
        // letter from the phrase index; 注 derives the next structurally legal Daqian symbol.
        if (prefs.keyboard.adaptiveTouchModel.get()) {
            val weights = when (profile) {
                InputProfile.ZHUYIN -> zhuyinCodec.nextSymbolWeights(rawInput)
                else -> queries.firstOrNull()?.let { lexicon.nextKeyWeights(it.pinyin) }.orEmpty()
            }
            AdaptiveTouchModel.publish(weights.isNotEmpty(), weights)
        }
        if (queries.isEmpty()) {
            return contextModel.nextCandidates(profile, precedingContext, maxCandidateCount)
                .map { prediction ->
                    PinyinContextSuggestionCandidate(
                        text = prediction.text,
                        confidence = (contextualTransitionBoost(prediction.count, 1) / 520.0).coerceIn(0.0, 1.0),
                        sourceProvider = this,
                        precedingContext = precedingContext,
                        allowLearning = !isPrivateSession,
                    )
                }
                .plus(latinCandidates)
                .distinctBy { it.text.toString() }
                .take(maxCandidateCount)
        }

        val learnedCount: (String) -> Int = { text -> learning.getInt(learningKey(profile, text), 0) }
        /**
         * [exactWordTexts] holds the words whose dictionary reading is *exactly* what has been typed.
         * They are floated to the front, because a word the user has finished typing should never sit
         * behind longer phrases that merely begin with the same letters.
         */
        fun contextuallyRank(
            entries: List<PinyinEntry>,
            exactWordTexts: Set<String> = emptySet(),
            correctedWordTexts: Set<String> = emptySet(),
        ): List<PinyinEntry> = rankExactWordsFirst(entries, exactWordTexts, correctedWordTexts) { entry ->
            entry.weight +
                boundedLearningBoost(learnedCount(entry.text)) +
                contextModel.boost(profile, precedingContext, entry.text)
        }
        return queries.flatMap { query ->
            val kotlinEntries = lexicon.suggestWithTypoCorrection(
                query = query.pinyin,
                maxCount = maxCandidateCount,
                learnedCount = learnedCount,
            )
            val existingTexts = kotlinEntries.asSequence().map(PinyinEntry::text).toHashSet()
            val nativeEntries = nativeRime.query(profile, query.pinyin, maxCandidateCount.coerceAtMost(96))
                .mapIndexedNotNull { index, text ->
                    // librime echoes the leading letters it could not compose as a candidate of their
                    // own — typing `wenxuejiang` returns a bare `w`. Stamped with `code = query.pinyin`
                    // below, it then looks like an exact match and floats to the top of the row on a
                    // synthetic weight of ~880. Same law as segmentation (v156): a pure-Latin run is
                    // never a Chinese reading. Mixed entries like AA制 are unaffected.
                    if (text.isNotEmpty() && text.all { it.code < 128 }) {
                        null
                    } else if (!existingTexts.add(text)) {
                        null
                    } else {
                        // Rime's order already contains its phrase/user-dictionary rank. Keep it below the
                        // strongest calibrated seed entries, while still allowing local context to lift it.
                        PinyinEntry(
                            code = query.pinyin,
                            text = text,
                            // Anchored to the median real entry (695) rather than near the ceiling, and
                            // floored at 450. The old 880→620 band meant librime's FIRST answer outranked
                            // 98.5% of the dictionary and its worst still beat 21% of it, so it won almost
                            // every close call on a number that encodes rime's ordering, not any frequency.
                            // Its top answer now ties an average word — it still surfaces when our own
                            // engine has nothing, without displacing vocabulary that carries real evidence.
                            weight = (RIME_TOP_WEIGHT - index * 3).coerceAtLeast(RIME_FLOOR_WEIGHT),
                        )
                    }
                }
            // Words whose reading is exactly the typed input. `PinyinLexicon.suggest()` already sorts
            // these first, but the contextual re-sort below used to discard that ordering, so a
            // finished two-syllable word (你係 for `nixi`) fell in behind heavier phrases that merely
            // share its prefix (你係咪, 你係咪呀…) and could only be reached by expanding the grid.
            //
            // Matched by text rather than by code on purpose: librime candidates are all stamped with
            // `code = query.pinyin` above, so keying on the code would promote every native phrase and
            // defeat the fix. Single characters are excluded because a bare syllable is already served
            // by the reserved character lane below, and phrase predictions should keep the top slots.
            val exactWordTexts = kotlinEntries.asSequence()
                .filter { it.code == query.pinyin && !it.text.isSingleUnicodeCharacter() }
                .map(PinyinEntry::text)
                .toHashSet()
            // Typo corrections: `suggestWithTypoCorrection` already finds these (typing `dadeiji` for
            // 搭飛機 hits the adjacent `d`/`f`, which is one edit from the real code `dafeiji`), but a
            // corrected entry keeps its OWN code, so the exact-match float above never applied to it
            // and it fell back to competing on raw weight — where librime's synthetic 880 beats a real
            // 850 dictionary entry. The correction was computed and then buried. Rank them just behind
            // exact matches and ahead of everything else.
            val correctedWordTexts = kotlinEntries.asSequence()
                .filter { it.code != query.pinyin && !it.text.isSingleUnicodeCharacter() }
                .filter { isWithinOneEdit(query.pinyin, it.code) }
                .map(PinyinEntry::text)
                .toHashSet()
            val fullEntries = contextuallyRank(kotlinEntries + nativeEntries, exactWordTexts, correctedWordTexts)
            // Words whose reading is a prefix of what has been typed — 大陸 for `dalufax`. These lead the
            // partial lane so the longest already-recognised chunk can be accepted in one tap.
            val prefixWords = contextuallyRank(
                lexicon.suggestPrefixWords(
                    query = query.pinyin,
                    maxCount = PREFIX_WORD_CANDIDATES.coerceAtMost(maxCandidateCount),
                    learnedCount = learnedCount,
                ),
            )
            val initialCharacters = contextuallyRank(
                lexicon.suggestInitialCharacters(
                    query = query.pinyin,
                    maxCount = INITIAL_CHARACTER_CANDIDATES.coerceAtMost(maxCandidateCount),
                    learnedCount = learnedCount,
                ),
            )
            // Reserve slots for the exact-syllable single characters so rare ones (跣, etc.) stay reachable
            // even when the syllable is shared by hundreds of higher-frequency words.
            val syllableCharacters = contextuallyRank(
                lexicon.charactersForExactSyllable(
                    code = query.pinyin,
                    maxCount = EXACT_SYLLABLE_CHARACTERS.coerceAtMost(maxCandidateCount),
                    learnedCount = learnedCount,
                ),
            )

            val fullCandidates = fullEntries.mapIndexed { index, entry ->
                PinyinWordSuggestionCandidate(
                    text = entry.text,
                    secondaryText = if (profile == InputProfile.ZHUYIN) null else entry.code,
                    confidence = (entry.weight.coerceIn(0, 1000) / 1000.0),
                    isEligibleForAutoCommit = index == 0,
                    isEligibleForUserRemoval = false,
                    sourceProvider = this,
                    inputCode = query.inputCode,
                    lookupCode = query.pinyin,
                    precedingContext = precedingContext,
                    allowLearning = !isPrivateSession,
                )
            }
            val partialCandidates = (prefixWords + initialCharacters).mapNotNull { entry ->
                val remaining = if (query.zhuyin != null) {
                    query.zhuyin.remainingAfterPinyinPrefix(entry.code)
                } else {
                    query.pinyin.removePrefix(entry.code).takeIf { query.pinyin.startsWith(entry.code) }
                } ?: return@mapNotNull null
                PinyinPartialSuggestionCandidate(
                    text = entry.text,
                    secondaryText = if (profile == InputProfile.ZHUYIN) null else entry.code,
                    confidence = (entry.weight.coerceIn(0, 1000) / 1000.0),
                    sourceProvider = this,
                    inputCode = query.inputCode,
                    lookupCode = query.pinyin,
                    remainingComposingText = remaining,
                    precedingContext = precedingContext,
                    allowLearning = !isPrivateSession,
                )
            }
            // Exact-syllable characters are normal (fully-committing) candidates; deduped against the full
            // list below, they simply guarantee rare characters a slot ahead of the long word tail.
            val syllableCharCandidates = syllableCharacters.map { entry ->
                PinyinWordSuggestionCandidate(
                    text = entry.text,
                    secondaryText = if (profile == InputProfile.ZHUYIN) null else entry.code,
                    confidence = (entry.weight.coerceIn(0, 1000) / 1000.0),
                    isEligibleForAutoCommit = false,
                    isEligibleForUserRemoval = false,
                    sourceProvider = this,
                    inputCode = query.inputCode,
                    lookupCode = query.pinyin,
                    precedingContext = precedingContext,
                    allowLearning = !isPrivateSession,
                )
            }
            // A character offered BOTH ways is destructive in its full-commit form: committing it
            // consumes the WHOLE input. librime returns 有 as a full candidate for `yourenhua`, the
            // character lane offers the same 有 as a partial (consume `you`, keep `renhua`) — and
            // because full candidates are emitted first, the `distinctBy { text }` below kept the
            // full one and dropped the partial. Tapping 有 therefore threw away `renhua` and never
            // started a teaching chain, which only begins on a partial pick.
            //
            // Whenever a text is available as a partial, that form wins: it consumes just its own
            // syllable and leaves the rest composing, which is the only non-lossy reading of a tap
            // on a single character mid-phrase.
            val partialTexts = partialCandidates.asSequence()
                .map { it.text.toString() }
                .toHashSet()
            val nonDestructiveFullCandidates =
                dropFullFormsAvailableAsPartial(fullCandidates, partialTexts) { it.text.toString() }
            buildList {
                val pivot = FULL_CANDIDATES_BEFORE_CHARACTERS.coerceAtMost(nonDestructiveFullCandidates.size)
                // A single character whose reading is exactly what was typed is not a lesser answer than a
                // multi-character one, but emitting the full lane first made it one: for `qu` the row read
                // 11區, 佢, 去, 區 — a weight-450 junk phrase taking first place from 佢 at 1000. Every
                // single-character Cantonese word (佢, 唔, 係, 嘅) sits behind whatever phrase happens to
                // share its code, which is why this shape was reported as happening "a lot".
                //
                // Merged rather than re-sorted, deliberately. Both lists arrive already ordered — the full
                // lane by contextual rank, the characters by weight — and re-sorting the result on weight is
                // precisely the mistake that discarded exact-match ordering in v141 and resurrected the v19
                // segmentation bug. A stable merge keeps each list's internal order intact and only decides
                // which one goes next.
                // Weight alone is still not enough: for `chuan` the row read 傳統, 創作, 創業, 創 … with the
                // exact readings 傳(820), 穿(818), 串(734) pushed behind 傳統(856) and 創作(849). Those are
                // not even the same syllable — `chuang…` merely starts with the letters `chuan`, so a
                // completed syllable was losing to continuations of a different one. A finished reading
                // outranks a mere prefix regardless of weight, which is what every mainstream IME does and
                // what the word lane already did via rankExactWordsFirst; single characters never got it
                // because they live in their own lane.
                addAll(
                    exactMatchesFirst(
                        mergeByConfidence(
                            nonDestructiveFullCandidates.take(pivot),
                            syllableCharCandidates,
                        ) { it.confidence ?: 0.0 },
                    ) { it.secondaryText?.toString() == query.pinyin },
                )
                addAll(partialCandidates)
                addAll(nonDestructiveFullCandidates.drop(pivot))
            }
        }.plus(latinCandidates).distinctBy { it.text.toString() }.take(maxCandidateCount)
    }

    /**
     * English/Latin candidates for Chinese input (issue: typing GPU/CIA/macOS mid-pinyin). Offers common
     * tech/brand/abbreviation terms that the input is a prefix of, plus the raw typed text itself so it can
     * always be committed verbatim (Gboard-style). Never auto-committed — Chinese candidates keep priority.
     */
    private fun buildLatinCandidates(raw: String): List<SuggestionCandidate> {
        val out = LinkedHashMap<String, SuggestionCandidate>()
        COMMON_LATIN_TERMS.asSequence()
            .filter { it.length > raw.length && it.startsWith(raw, ignoreCase = true) }
            .take(4)
            .forEach { term ->
                out[term.lowercase()] = WordSuggestionCandidate(
                    text = term, confidence = 0.2, isEligibleForAutoCommit = false,
                    isEligibleForUserRemoval = false, sourceProvider = this,
                )
            }
        out.putIfAbsent(
            raw.lowercase(),
            WordSuggestionCandidate(
                text = raw, confidence = 0.15, isEligibleForAutoCommit = false,
                isEligibleForUserRemoval = false, sourceProvider = this,
            ),
        )
        return out.values.toList()
    }

    override suspend fun notifySuggestionAccepted(subtype: Subtype, candidate: SuggestionCandidate) {
        val profile = InputProfile.from(subtype) ?: return
        val pinyinCandidate = candidate as? PinyinSuggestionCandidate ?: return
        if (!profile.usesChineseConversion || candidate.sourceProvider !== this || !pinyinCandidate.allowLearning) return
        val key = learningKey(profile, candidate.text.toString())
        val next = (learning.getInt(key, 0) + 1).coerceAtMost(10_000)
        learning.edit().putInt(key, next).apply()
        contextModel.learn(profile, pinyinCandidate.precedingContext, candidate.text.toString())
        if (pinyinCandidate !is PinyinPartialSuggestionCandidate && pinyinCandidate.lookupCode.isNotEmpty()) {
            nativeRime.learn(profile, pinyinCandidate.lookupCode, candidate.text.toString())
        }

        synchronized(teachingLock) {
            val existing = teachingSessions[profile]
            // The chain continues only when the next pick resumes exactly where the last one stopped.
            // A mismatch here is not the reason phrases lost their earlier characters — that was the
            // candidate list offering the character's destructive full-commit form instead of its
            // partial one, so the chain never started (see dropFullFormsAvailableAsPartial).
            val continuing = existing?.takeIf { session ->
                session.expectedCode == pinyinCandidate.inputCode
            }
            TypingTelemetry.candidatePick(
                text = pinyinCandidate.text.toString(),
                partial = pinyinCandidate is PinyinPartialSuggestionCandidate,
                inputCode = pinyinCandidate.inputCode,
                remaining = (pinyinCandidate as? PinyinPartialSuggestionCandidate)?.remainingComposingText.orEmpty(),
                sessionExpected = existing?.expectedCode,
                chainContinues = continuing != null,
                profile = profile.name,
            )
            if (pinyinCandidate is PinyinPartialSuggestionCandidate) {
                val session = continuing ?: TeachingSession(
                    originalCode = pinyinCandidate.lookupCode,
                    expectedCode = pinyinCandidate.inputCode,
                    accumulatedText = "",
                )
                teachingSessions[profile] = session.copy(
                    expectedCode = pinyinCandidate.remainingComposingText,
                    accumulatedText = session.accumulatedText + pinyinCandidate.text,
                )
            } else if (continuing != null) {
                val taughtText = continuing.accumulatedText + pinyinCandidate.text
                savePersonalPhrase(profile, continuing.originalCode, taughtText)
                teachingSessions.remove(profile)
            } else {
                teachingSessions.remove(profile)
            }
        }
    }

    override suspend fun notifySuggestionReverted(subtype: Subtype, candidate: SuggestionCandidate) {
        val profile = InputProfile.from(subtype) ?: return
        val pinyinCandidate = candidate as? PinyinSuggestionCandidate ?: return
        if (
            !profile.usesChineseConversion ||
            candidate.sourceProvider !== this ||
            !pinyinCandidate.allowLearning
        ) {
            return
        }
        val key = learningKey(profile, candidate.text.toString())
        val current = learning.getInt(key, 0)
        if (current > 0) {
            learning.edit().apply {
                if (current == 1) remove(key) else putInt(key, current - 1)
            }.apply()
        }
        // A deletion immediately after a partial teaching choice cancels that in-progress phrase rather than
        // allowing an accidental selection to be saved on the next candidate.
        synchronized(teachingLock) { teachingSessions.remove(profile) }
    }

    override suspend fun removeSuggestion(subtype: Subtype, candidate: SuggestionCandidate): Boolean = false

    override suspend fun getListOfWords(subtype: Subtype): List<String> {
        val profile = InputProfile.from(subtype) ?: return emptyList()
        return lexicons[profile]?.allEntries()?.map(PinyinEntry::text).orEmpty()
    }

    override suspend fun getFrequencyForWord(subtype: Subtype, word: String): Double {
        val profile = InputProfile.from(subtype) ?: return 0.0
        val weight = lexicons[profile]?.allEntries()?.firstOrNull { it.text == word }?.weight ?: return 0.0
        return weight.coerceIn(0, 1000) / 1000.0
    }

    override suspend fun spell(
        subtype: Subtype,
        word: String,
        precedingWords: List<String>,
        followingWords: List<String>,
        maxSuggestionCount: Int,
        allowPossiblyOffensive: Boolean,
        isPrivateSession: Boolean,
    ): SpellingResult = SpellingResult.validWord()

    override suspend fun determineLocalComposing(
        subtype: Subtype,
        textBeforeSelection: CharSequence,
        breakIterators: BreakIteratorGroup,
        localLastCommitPosition: Int,
    ): EditorRange = breakIterators.character(subtype.primaryLocale) { iterator ->
        iterator.setText(textBeforeSelection.toString())
        val end = iterator.last()
        val profile = InputProfile.from(subtype)
        var start = end
        var previous = iterator.previous()
        while (previous != BreakIterator.DONE && start > localLastCommitPosition) {
            val chunk = textBeforeSelection.substring(previous, start)
            val valid = when (profile) {
                InputProfile.ZHUYIN -> chunk.all(ZhuyinCodec::isCompositionChar)
                else -> chunk.all { it.lowercaseChar() in 'a'..'z' }
            }
            if (!valid) break
            start = previous
            previous = iterator.previous()
        }
        if (start == end) EditorRange.Unspecified else EditorRange(start, end)
    }

    override val forcesSuggestionOn: Boolean = true

    override suspend fun destroy() {
        nativeRime.destroy()
        lexicons = emptyMap()
        synchronized(teachingLock) { teachingSessions.clear() }
    }

    private fun learningKey(profile: InputProfile, text: String): String =
        "${profile.learningProfile.name}:$text"

    private fun personalPhrasesKey(profile: InputProfile): String = PersonalPhrases.key(profile)

    private fun refreshPersonalPhrasesIfNeeded() {
        val revision = PersonalPhrases.revision.get()
        if (revision == appliedLearningRevision) return
        lexicons.forEach { (profile, lexicon) ->
            loadPersonalPhrases(profile).forEach(lexicon::addDynamicEntry)
        }
        appliedLearningRevision = revision
    }

    private fun loadPersonalPhrases(profile: InputProfile): List<PinyinEntry> =
        learning.getStringSet(personalPhrasesKey(profile), emptySet()).orEmpty().mapNotNull { row ->
            val fields = row.split('\t')
            if (fields.size != 2) return@mapNotNull null
            val code = normalizePinyin(fields[0])
            val text = fields[1].trim()
            if (code.isEmpty() || text.isEmpty()) null else PinyinEntry(code, text, PERSONAL_PHRASE_WEIGHT)
        }

    private fun savePersonalPhrase(profile: InputProfile, code: String, text: String) {
        val normalizedCode = normalizePinyin(code)
        if (normalizedCode.isEmpty() || text.isBlank()) return
        val entry = PinyinEntry(normalizedCode, text, PERSONAL_PHRASE_WEIGHT)
        lexicons.filterKeys { it.learningProfile == profile.learningProfile }
            .values.forEach { it.addDynamicEntry(entry) }
        val learnedPhraseKey = learningKey(profile, text)
        val learnedPhraseCount = (learning.getInt(learnedPhraseKey, 0) + 1).coerceAtMost(10_000)
        val key = personalPhrasesKey(profile)
        val rows = learning.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        rows += "$normalizedCode\t$text"
        learning.edit()
            .putInt(learnedPhraseKey, learnedPhraseCount)
            .putStringSet(key, rows)
            .apply()
    }
}

internal data class PinyinEntry(val code: String, val text: String, val weight: Int)

private sealed interface PinyinSuggestionCandidate : SuggestionCandidate {
    val inputCode: String
    val lookupCode: String
    val precedingContext: String
    val allowLearning: Boolean
}

private data class PinyinWordSuggestionCandidate(
    override val text: CharSequence,
    override val secondaryText: CharSequence?,
    override val confidence: Double,
    override val isEligibleForAutoCommit: Boolean,
    override val isEligibleForUserRemoval: Boolean,
    override val sourceProvider: SuggestionProvider?,
    override val inputCode: String,
    override val lookupCode: String,
    override val precedingContext: String,
    override val allowLearning: Boolean,
) : PinyinSuggestionCandidate {
    override val icon = null
}

private data class PinyinPartialSuggestionCandidate(
    override val text: CharSequence,
    override val secondaryText: CharSequence?,
    override val confidence: Double,
    override val sourceProvider: SuggestionProvider?,
    override val inputCode: String,
    override val lookupCode: String,
    override val remainingComposingText: String,
    override val precedingContext: String,
    override val allowLearning: Boolean,
) : PinyinSuggestionCandidate, PartiallyCommittingSuggestionCandidate {
    override val isEligibleForAutoCommit = false
    override val isEligibleForUserRemoval = false
    override val icon = null
}

private data class PinyinContextSuggestionCandidate(
    override val text: CharSequence,
    override val confidence: Double,
    override val sourceProvider: SuggestionProvider?,
    override val precedingContext: String,
    override val allowLearning: Boolean,
) : PinyinSuggestionCandidate {
    override val secondaryText: CharSequence? = null
    override val isEligibleForAutoCommit = false
    override val isEligibleForUserRemoval = false
    override val icon = null
    override val inputCode = ""
    override val lookupCode = ""
}

/** Deterministic sorted prefix index. It is intentionally independent of Android for unit tests. */
internal class PinyinLexicon private constructor(internal val entries: List<PinyinEntry>) {
    private val dynamicEntries = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, PinyinEntry>()
    private val entriesByCode by lazy {
        entries.sortedWith(
            compareBy<PinyinEntry>(PinyinEntry::code)
                .thenByDescending(PinyinEntry::weight)
                .thenBy(PinyinEntry::text),
        )
    }

    /**
     * Unique spellings grouped by length. This index is built only after the first failed normal
     * lookup, keeping ordinary typing on the fast binary-search path. It stores spellings rather
     * than duplicating the full dictionary entries.
     */
    private val codesByLength by lazy {
        buildMap<Int, MutableList<String>> {
            var previous: String? = null
            entriesByCode.forEach { entry ->
                if (entry.code != previous) {
                    getOrPut(entry.code.length) { mutableListOf() } += entry.code
                    previous = entry.code
                }
            }
        }
    }

    fun suggest(
        query: String,
        maxCount: Int,
        learnedCount: (String) -> Int = { 0 },
    ): List<PinyinEntry> {
        if (query.isEmpty() || maxCount <= 0) return emptyList()

        // Binary-search into the matching prefix range rather than scanning the full ~100k-entry
        // Terra dictionary on every keypress. Short prefixes can still span many entries, but only
        // that contiguous range is ranked.
        val start = entriesByCode.lowerBound(query)
        val matchingByKey = linkedMapOf<Pair<String, String>, PinyinEntry>()
        if (start < entriesByCode.size && entriesByCode[start].code.startsWith(query)) {
            var index = start
            while (index < entriesByCode.size) {
                val entry = entriesByCode[index]
                if (!entry.code.startsWith(query)) break
                matchingByKey[entry.code to entry.text] = entry
                index += 1
            }
        }
        dynamicEntries.values.forEach { entry ->
            if (entry.code.startsWith(query)) matchingByKey[entry.code to entry.text] = entry
        }
        val matching = matchingByKey.values

        val learnedScores = HashMap<String, Int>()
        fun learnedScore(text: String): Int = learnedScores.getOrPut(text) { learnedCount(text) }
        return matching.asSequence()
            .sortedWith(
                compareByDescending<PinyinEntry> { it.code == query }
                    .thenByDescending { it.weight + boundedLearningBoost(learnedScore(it.text)) }
                    .thenByDescending(PinyinEntry::weight)
                    .thenBy { it.code.length }
                    .thenBy(PinyinEntry::text),
            )
            .take(maxCount)
            .toList()
    }

    /**
     * Multi-character WORDS whose reading is a prefix of the query, longest prefix first.
     *
     * [suggestInitialCharacters] filters to `isSingleUnicodeCharacter`, so the partial lane could only
     * ever offer one character at a time. When no complete parse existed, that was the whole row:
     * typing `dalufax` for 大陸法系 returned 打, 大, 嗒, 達 … — first-syllable characters — with no way
     * to accept the 大陸 the engine had already found two keystrokes earlier. Gboard offers 大陸 then
     * 法系; we offered 大, then 陸, then 法, which is what "no pair recognition" meant.
     *
     * Longest prefix first, because 大陸 (`dalu`, leaving `fax`) is a better offer than 大 (`da`,
     * leaving `lufax`) whenever both exist — it commits more of what the user has already typed.
     * Emitted as partials, so accepting one consumes only its own syllables and leaves the remainder
     * composing; the full-commit form of the same text is dropped by dropFullFormsAvailableAsPartial,
     * which is what stops a tap from eating the rest of the input (the `yourenhua` defect).
     */
    fun suggestPrefixWords(
        query: String,
        maxCount: Int,
        learnedCount: (String) -> Int = { 0 },
    ): List<PinyinEntry> {
        if (query.length < 2 || maxCount <= 0) return emptyList()
        val out = LinkedHashMap<String, PinyinEntry>()
        for (length in minOf(query.length - 1, MAX_PREFIX_WORD_CODE) downTo 2) {
            exactEntries(query.substring(0, length)).asSequence()
                .filterNot { it.text.isSingleUnicodeCharacter() }
                // Same law as segmentation: a bare Latin run is never a Chinese reading.
                .filterNot { entry -> entry.text.isNotEmpty() && entry.text.all { it.code < 128 } }
                .sortedWith(
                    compareByDescending<PinyinEntry> {
                        it.weight + boundedLearningBoost(learnedCount(it.text))
                    }
                        .thenByDescending(PinyinEntry::weight)
                        .thenBy(PinyinEntry::text),
                )
                .forEach { entry -> out.putIfAbsent(entry.text, entry) }
            if (out.size >= maxCount) break
        }
        return out.values.take(maxCount).toList()
    }

    fun suggestInitialCharacters(
        query: String,
        maxCount: Int,
        learnedCount: (String) -> Int = { 0 },
    ): List<PinyinEntry> {
        if (query.length < 2 || maxCount <= 0) return emptyList()
        val possibleLengths = (1..minOf(query.length - 1, 6)).reversed()
        val preferredLength = possibleLengths.firstOrNull { length ->
            exactEntries(query.substring(0, length)).any { it.text.isSingleUnicodeCharacter() } &&
                canFullySegment(query.substring(length))
        } ?: possibleLengths.firstOrNull { length ->
            exactEntries(query.substring(0, length)).any { it.text.isSingleUnicodeCharacter() }
        } ?: return emptyList()

        return exactEntries(query.substring(0, preferredLength)).asSequence()
            .filter { it.text.isSingleUnicodeCharacter() }
            .sortedWith(
                compareByDescending<PinyinEntry> { it.weight + boundedLearningBoost(learnedCount(it.text)) }
                    .thenByDescending(PinyinEntry::weight)
                    .thenBy(PinyinEntry::text),
            )
            .distinctBy(PinyinEntry::text)
            .take(maxCount)
            .toList()
    }

    /**
     * Single characters whose code is EXACTLY [code] (one complete syllable), ranked by learning then
     * weight. Used to guarantee that a rare character (e.g. 跣 xian, ranked ~#44 of 97 `xian` characters) is
     * reachable: typing a bare syllable otherwise floods the candidate list with hundreds of common *words*
     * that share the sound (現在, 先生…), burying the character far past any candidate cap. Reserving slots
     * for the exact-syllable characters surfaces them in the expanded grid regardless of word competition.
     */
    fun charactersForExactSyllable(
        code: String,
        maxCount: Int,
        learnedCount: (String) -> Int = { 0 },
    ): List<PinyinEntry> {
        if (code.isEmpty() || maxCount <= 0) return emptyList()
        return exactEntries(code).asSequence()
            .filter { it.text.isSingleUnicodeCharacter() }
            .sortedWith(
                compareByDescending<PinyinEntry> { it.weight + boundedLearningBoost(learnedCount(it.text)) }
                    .thenByDescending(PinyinEntry::weight)
                    .thenBy(PinyinEntry::text),
            )
            .distinctBy(PinyinEntry::text)
            .take(maxCount)
            .toList()
    }

    private fun canFullySegment(query: String): Boolean {
        if (query.isEmpty()) return true
        val reachable = BooleanArray(query.length + 1)
        reachable[0] = true
        for (start in query.indices) {
            if (!reachable[start]) continue
            for (end in (start + 1)..query.length) {
                if (exactEntries(query.substring(start, end)).isNotEmpty()) reachable[end] = true
            }
        }
        return reachable[query.length]
    }

    fun addDynamicEntry(entry: PinyinEntry) {
        dynamicEntries[entry.code to entry.text] = entry
    }

    fun allEntries(): List<PinyinEntry> = entries + dynamicEntries.values

    /**
     * P(next Latin key | current Pinyin prefix), derived from unique dictionary spellings rather than from
     * candidate rows. Counting each spelling once prevents a syllable with many homophones from overwhelming
     * the touch model merely because it has more dictionary entries.
     */
    /**
     * The weight of the strongest entry whose reading starts with [pinyin] — i.e. how much real
     * vocabulary lives behind that syllable. Used to give Zhuyin syllables the evidence their own table
     * does not carry, since ㄅㄚ and `ba` are the same sound in two notations.
     */
    fun bestPrefixWeight(pinyin: String): Int {
        if (pinyin.isEmpty()) return 0
        var index = entriesByCode.lowerBound(pinyin)
        var best = 0
        while (index < entriesByCode.size) {
            val entry = entriesByCode[index]
            if (!entry.code.startsWith(pinyin)) break
            if (entry.weight > best) best = entry.weight
            index += 1
        }
        return best
    }

    fun nextKeyWeights(query: String, maxSpellings: Int = 2_500): Map<Int, Double> {
        if (query.length < 2 || maxSpellings <= 0) return emptyMap()
        val spellingWeights = linkedMapOf<String, Int>()
        val start = entriesByCode.lowerBound(query)
        var index = start
        while (index < entriesByCode.size && spellingWeights.size < maxSpellings) {
            val entry = entriesByCode[index]
            if (!entry.code.startsWith(query)) break
            if (entry.code.length > query.length) {
                val previous = spellingWeights[entry.code]
                if (previous == null || entry.weight > previous) spellingWeights[entry.code] = entry.weight
            }
            index += 1
        }
        dynamicEntries.values.forEach { entry ->
            if (entry.code.startsWith(query) && entry.code.length > query.length) {
                val previous = spellingWeights[entry.code]
                if (previous == null || entry.weight > previous) spellingWeights[entry.code] = entry.weight
            }
        }
        val weights = linkedMapOf<Int, Double>()
        spellingWeights.forEach { (spelling, weight) ->
            val next = spelling[query.length]
            if (next in 'a'..'z') {
                weights[next.code] = (weights[next.code] ?: 0.0) + weight.coerceAtLeast(1).toDouble()
            }
        }
        val total = weights.values.sum()
        return if (total <= 0.0) emptyMap() else weights.mapValues { it.value / total }
    }

    /** Raises the verified Rime Essay frequency layer above similarly scored generated overlay rows. */
    fun withFrequencyConfidenceBonus(bonus: Int = 100): PinyinLexicon =
        PinyinLexicon(entries.map { it.copy(weight = (it.weight + bonus).coerceAtMost(1000)) })

    /**
     * The profile TSVs mix hand-curated rows with large AI-generated expansions. Keep explicitly curated
     * high-confidence rows (990+) intact, but cap the unverified bulk so it remains searchable without
     * outranking ordinary words backed by Rime Essay frequency.
     */
    fun withGeneratedOverlayCap(cap: Int = 890, trustedFloor: Int = 990): PinyinLexicon =
        PinyinLexicon(
            entries.map { entry ->
                if (entry.weight >= trustedFloor) entry else entry.copy(weight = entry.weight.coerceAtMost(cap))
            },
        )

    /**
     * Applies hand-curated rows on top of everything merged so far. Unlike [merge], which keeps the
     * strongest evidence, a curated row REPLACES its code/text pair, so it can demote as well as promote:
     * 的 on `di` has to go below 睇, and no amount of raising 睇 fixes a tie broken by code point.
     */
    fun overriddenBy(curated: PinyinLexicon): PinyinLexicon {
        val byKey = linkedMapOf<Pair<String, String>, PinyinEntry>()
        entries.forEach { byKey[it.code to it.text] = it }
        curated.entries.forEach { byKey[it.code to it.text] = it }
        return PinyinLexicon(byKey.values.toList())
    }

    /**
     * Keeps exact spellings stable. When there is no exact spelling, recover a single insertion, deletion,
     * substitution, or adjacent transposition even if the typo happens to be a prefix of an obscure entry.
     * Corrected codes are ranked with QWERTY proximity plus corpus frequency and stay user-selectable.
     */
    fun suggestWithTypoCorrection(
        query: String,
        maxCount: Int,
        learnedCount: (String) -> Int = { 0 },
    ): List<PinyinEntry> {
        val normal = suggest(query, maxCount, learnedCount)
        if (normal.any { it.code == query } || query.length < 2 || maxCount <= 0) return normal

        val correctedCodes = ((query.length - 1)..(query.length + 1))
            .asSequence()
            .flatMap { length -> codesByLength[length].orEmpty().asSequence() }
            .filter { candidate -> isWithinOneEdit(query, candidate) }
            .mapNotNull { code ->
                // One edit by COUNT is not the same as one plausible slip. `youyige` → `youzige`
                // (有資格) is a single substitution, but `y` and `z` sit at opposite corners of the
                // keyboard — nobody hits one reaching for the other. Admitting it let an unrelated
                // word be promoted above 有一個, the reading actually typed. Gate on the same spatial
                // budget the slip-aware segmenter uses so only real finger slips qualify.
                val penalty = pinyinEditPenalty(query, code)
                if (penalty > MAX_PLAUSIBLE_EDIT_PENALTY) return@mapNotNull null
                val exactEntries = exactEntries(code)
                val topWeight = exactEntries.maxOfOrNull(PinyinEntry::weight).orZero()
                CorrectedCode(code, topWeight - penalty, topWeight)
            }
            .sortedWith(
                compareByDescending<CorrectedCode>(CorrectedCode::score)
                    .thenByDescending(CorrectedCode::topWeight)
                    .thenBy(CorrectedCode::code),
            )
            .take(3)
            .map(CorrectedCode::code)
            .toList()
        val corrected = correctedCodes.asSequence()
            .flatMap { code -> exactEntries(code).asSequence() }
            .sortedWith(
                compareByDescending<PinyinEntry> { it.weight + boundedLearningBoost(learnedCount(it.text)) }
                    .thenByDescending(PinyinEntry::weight)
                    .thenBy(PinyinEntry::text),
            )
            .distinctBy(PinyinEntry::text)
            .take(minOf(maxCount, 3))
            .toList()
        // Corrections must NOT short-circuit segmentation. 有一個 is not a dictionary code — it exists
        // only as the parse `you|yige` — so returning here the moment any whole-code correction existed
        // meant the correctly typed reading was never produced locally at all, and the correction was
        // left as the only local candidate for the ranker to float. Compute both, then merge.
        //
        // Once a continuous input becomes longer than any dictionary prefix, compose it from known
        // words/characters instead of dropping the candidate row. Native librime will eventually own
        // this job; this bounded beam search makes the bridge useful for multi-word input today.
        val segmented = suggestSegmented(query, maxCount, learnedCount)
        // An adjacent-key slip survives segmentation untouched, because the wrong letters still spell
        // something legal (`youyuge` parses happily as 由於個-ish nonsense). So slip variants are always
        // considered rather than gated behind a lookup failure, and the two sets are then ranked
        // together on score: a corrected reading wins only by being better, not by being a correction.
        val slipped = suggestSegmentedWithKeySlips(query, maxCount, learnedCount)
        if (segmented.isNotEmpty() || slipped.isNotEmpty() || corrected.isNotEmpty()) {
            // Order matters and must NOT be re-sorted by weight. `suggestSegmented` encodes the
            // fewest-segment discipline in its own score (the 100k per-segment penalty), and average
            // weight does not preserve it: the fragmented `由T毆打哦W誒` parse averages 981 because those
            // junk single-letter entries weigh 1000, while the correct 由頭到尾 averages 887. Re-sorting
            // here resurrects the exact bug the segmentation fix was written to kill.
            // Literal parses first, then slips, then whole-code corrections — a correction is the
            // least likely of the three to be what was typed, so it never precedes a literal reading.
            // The order above survives this function, but not the ranking that follows it. The weight
            // clamp inside suggestSegmented is PER CALL, and every slip variant is its own call — so each
            // one starts again from a ceiling of 1000 and can be handed a higher weight than the literal
            // reading, which any later weight sort then floats to the top. Observed for `wenxuejiang`:
            // 哦恩學講 (a `w`→`e` slip, 哦 being keyed `e`) sat ahead of the clean two-segment 文學+獎.
            //
            // Cascading the ceilings makes the documented order hold under ranking as well as here: a slip
            // ranks below every literal parse, and a whole-code correction below every slip. Each is still
            // reachable — none is dropped — but neither can precede what was actually typed.
            val literalFloor = segmented.minOfOrNull(PinyinEntry::weight) ?: 1000
            val demotedSlips = slipped.map {
                it.copy(weight = minOf(it.weight, literalFloor - 1).coerceAtLeast(1))
            }
            val slipFloor = demotedSlips.minOfOrNull(PinyinEntry::weight) ?: literalFloor
            val demotedCorrections = corrected.map {
                it.copy(weight = minOf(it.weight, slipFloor - 1).coerceAtLeast(1))
            }
            return (segmented + demotedSlips + demotedCorrections)
                .plus(normal)
                .distinctBy(PinyinEntry::text)
                .take(maxCount)
        }
        if (normal.isNotEmpty()) return normal
        return emptyList()
    }

    private data class CorrectedCode(val code: String, val score: Int, val topWeight: Int)

    private data class SegmentedPath(
        val text: String,
        val score: Int,
        val weightTotal: Int,
        val segmentCount: Int,
    )

    private fun suggestSegmented(
        query: String,
        maxCount: Int,
        learnedCount: (String) -> Int,
    ): List<PinyinEntry> {
        if (query.length < 4) return emptyList()
        // Prefer the parse with the FEWEST dictionary segments — the correct maximal-munch Pinyin
        // segmentation (e.g. "youtoudaowei" -> you|tou|dao|wei, not you|t|ou|da|o|w|ei). Every segment
        // costs this fixed penalty, which dwarfs the per-segment weight/phrase/learned bonuses (all a few
        // thousand at most, weights are 0..1000), so adding a segment can never win on weight alone. Without
        // it, each extra segment added `weight - 350 > 0`, which rewarded maximal fragmentation and pulled in
        // junk single-letter entries (e.g. "t" -> "T"). Weight then only breaks ties among equal-length parses.
        val segmentPenalty = 100_000
        val paths = Array(query.length + 1) { mutableListOf<SegmentedPath>() }
        paths[0] += SegmentedPath(text = "", score = 0, weightTotal = 0, segmentCount = 0)

        for (end in 1..query.length) {
            val atEnd = ArrayList<SegmentedPath>()
            for (start in 0 until end) {
                if (paths[start].isEmpty()) continue
                val code = query.substring(start, end)
                val entriesForCode = exactEntries(code).asSequence()
                    // A bare Latin letter is not a Chinese reading, and must never be a parse segment.
                    // The dictionary carries 38 pure-ASCII entries (`t`→T, `w`→w, `a`→A, all at 450), and
                    // the segmenter was using them to bridge letters it could not otherwise parse: typing
                    // `wuxinegewenti` produced 唔喺呢T at 7 letters, 唔喺呢個w at 9, and 唔喺呢個w哦 at 10 —
                    // junk leading the row at every intermediate length, which is what "worse the more I
                    // type" actually was. They stay in the lexicon for direct lookup (typing `acg` still
                    // offers ACG, and buildLatinCandidates always offers the raw text); they are excluded
                    // only from composition, where they can never be right.
                    .filterNot { entry -> entry.text.isNotEmpty() && entry.text.all { it.code < 128 } }
                    .sortedWith(
                        compareByDescending<PinyinEntry> {
                            it.weight + boundedLearningBoost(learnedCount(it.text))
                        }
                            .thenByDescending(PinyinEntry::weight)
                            .thenBy(PinyinEntry::text),
                    )
                    .take(4)
                    .toList()
                if (entriesForCode.isEmpty()) continue

                paths[start].forEach { path ->
                    entriesForCode.forEach { entry ->
                        val phraseBonus = (entry.text.length - 1).coerceAtLeast(0) * 250
                        val learnedBonus = boundedLearningBoost(learnedCount(entry.text))
                        // Weight is NOT multiplied by character count. It used to be, and that made length
                        // beat frequency outright: 安得 — classical Chinese for "how could one obtain",
                        // weight 787 — scored 787×2+250 = 1824, while 的, the commonest word in the
                        // language at weight 1000, scored 1000. Any two-character word above ~375 beat it.
                        // That is how `pianqiande` returned 駢枝安得 (a Zhuangzi metaphor for a redundant
                        // branch) ahead of 騙錢的.
                        //
                        // Preferring longer chunks is already expressed twice over — the 100k per-segment
                        // penalty, and phraseBonus — so the multiplier was a third statement of the same
                        // preference, loud enough to drown out what the weights actually say.
                        atEnd += SegmentedPath(
                            text = path.text + entry.text,
                            score = path.score + entry.weight + phraseBonus + learnedBonus - segmentPenalty,
                            weightTotal = path.weightTotal + entry.weight,
                            segmentCount = path.segmentCount + 1,
                        )
                    }
                }
            }
            paths[end] += atEnd.asSequence()
                .sortedByDescending(SegmentedPath::score)
                .distinctBy(SegmentedPath::text)
                .take(16)
        }

        // The parses are ordered correctly above — `score` carries the fewest-segment discipline — and
        // then that ordering was thrown away right here, because the entry weight was the segment
        // AVERAGE. Averaging rewards adding a heavy short syllable: for `zhongyanggongyuan`,
        // 中央(798)+公園(772) averages 785, while 中央(798)+公寓(765)+按(843) averages 802, so the
        // three-piece parse won every later weight-based sort and 中央公寓按 took first place. The
        // trailing 按/啊/阿 on nonsense candidates is that arithmetic, visible.
        //
        // The weights are therefore clamped to be strictly decreasing along the parse order, so no
        // downstream sort can reorder them. Deliberately a ceiling rather than a new formula: values stay
        // on their natural 0..1000 scale, so how these compete against librime and dictionary entries is
        // unchanged, and there is no invented constant to tune.
        var ceiling = 1000
        return paths[query.length].asSequence()
            .sortedByDescending(SegmentedPath::score)
            .distinctBy(SegmentedPath::text)
            .take(maxCount)
            .map { path ->
                val average = (path.weightTotal / path.segmentCount.coerceAtLeast(1)).coerceIn(0, 1000)
                val weight = minOf(average, ceiling).coerceAtLeast(1)
                ceiling = weight - 1
                PinyinEntry(code = query, text = path.text, weight = weight)
            }
            .toList()
    }

    /**
     * Segmented parses that additionally tolerate ONE adjacent-key slip.
     *
     * The whole-code corrector cannot help with continuous input, because the phrase people actually
     * type is usually not a dictionary code at all: 有一個 is composed as `you|yi|ge` and exists nowhere
     * as `youyige`. So typing `youyuge` (`u` for the neighbouring `i`) produced a legal-but-wrong parse
     * with nothing to correct against — the slip was invisible to every existing path.
     *
     * Adjacent slips are exactly the ones that hurt (`u`/`i`, `a`/`s`, `i`/`k`), because they usually
     * still spell something legal. Each variant's parse is penalised by the same spatial cost the
     * whole-code corrector uses, so a slip-corrected reading has to be meaningfully better than the
     * literal one to win rather than merely existing.
     */
    fun suggestSegmentedWithKeySlips(
        query: String,
        maxCount: Int,
        learnedCount: (String) -> Int = { 0 },
    ): List<PinyinEntry> {
        if (query.length < MIN_SEGMENTED_LENGTH || maxCount <= 0) return emptyList()
        val out = mutableListOf<PinyinEntry>()
        var variantBudget = MAX_KEY_SLIP_VARIANTS
        for (index in query.indices) {
            if (variantBudget <= 0) break
            for (neighbour in neighbourKeys(query[index])) {
                if (variantBudget <= 0) break
                variantBudget -= 1
                val variant = query.substring(0, index) + neighbour + query.substring(index + 1)
                val penalty = pinyinEditPenalty(query, variant)
                if (penalty >= 10_000) continue
                suggestSegmented(variant, PER_VARIANT_PARSES, learnedCount).forEach { entry ->
                    // Reported under the typed code so these compete directly with the literal parses
                    // on score. Bucketing them as "corrections" would rank them above every literal
                    // reading, which is the opposite of the intended comparison.
                    out += entry.copy(
                        code = query,
                        weight = (entry.weight - penalty).coerceAtLeast(1),
                    )
                }
            }
        }
        return out.asSequence()
            .sortedByDescending(PinyinEntry::weight)
            .distinctBy(PinyinEntry::text)
            .take(maxCount)
            .toList()
    }

    private fun exactEntries(code: String): List<PinyinEntry> {
        val start = entriesByCode.lowerBound(code)
        val exact = linkedMapOf<Pair<String, String>, PinyinEntry>()
        if (start < entriesByCode.size && entriesByCode[start].code == code) {
            var end = start
            while (end < entriesByCode.size && entriesByCode[end].code == code) {
                val entry = entriesByCode[end]
                exact[entry.code to entry.text] = entry
                end += 1
            }
        }
        dynamicEntries.values.forEach { entry ->
            if (entry.code == code) exact[entry.code to entry.text] = entry
        }
        return exact.values.toList()
    }

    companion object {
        fun parse(reader: java.io.Reader): PinyinLexicon {
            val entries = reader.readLines().mapIndexedNotNull { index, raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith('#')) return@mapIndexedNotNull null
                val fields = line.split('\t')
                require(fields.size == 3) { "Invalid Pinyin lexicon row ${index + 1}" }
                val code = normalizePinyin(fields[0])
                require(code.isNotEmpty() && code == fields[0]) {
                    "Invalid Pinyin code '${fields[0]}' on row ${index + 1}"
                }
                val text = fields[1].trim()
                require(text.isNotEmpty()) { "Empty candidate on row ${index + 1}" }
                val weight = fields[2].toInt()
                PinyinEntry(code, text, weight)
            }
            require(entries.distinctBy { it.code to it.text }.size == entries.size) {
                "Duplicate Pinyin lexicon entry"
            }
            return PinyinLexicon(entries)
        }

        /** Parses Rime's `text<TAB>pinyin<TAB>weight` dictionary rows. */
        fun parseRime(reader: java.io.Reader, defaultWeight: Int = 500): PinyinLexicon {
            val deduplicated = linkedMapOf<Pair<String, String>, PinyinEntry>()
            reader.forEachLine { raw ->
                if (raw.isBlank() || raw.startsWith('#')) return@forEachLine
                val fields = raw.split('\t')
                if (fields.size < 2) return@forEachLine // YAML header/footer
                val text = fields[0].trim()
                val code = normalizePinyin(fields[1])
                if (text.isEmpty() || code.isEmpty()) return@forEachLine
                val weight = fields.getOrNull(2).rimeWeightOrDefault(defaultWeight)
                val entry = PinyinEntry(code = code, text = text, weight = weight)
                val key = code to text
                val previous = deduplicated[key]
                if (previous == null || entry.weight > previous.weight) {
                    deduplicated[key] = entry
                }
            }
            require(deduplicated.isNotEmpty()) { "Rime Pinyin dictionary contains no entries" }
            return PinyinLexicon(deduplicated.values.toList())
        }

        /** Preserve the strongest evidence when multiple sources contain the same code/text pair. */
        /**
         * The 粵 lexicon, built by one function so the app and the tests cannot drift apart. The curated
         * core list goes last and wins on its own readings ([overriddenBy]).
         */
        fun assembleCantonese(
            shared: PinyinLexicon,
            modern: PinyinLexicon,
            overlay: PinyinLexicon,
            core: PinyinLexicon,
        ): PinyinLexicon = merge(shared, modern, overlay.withGeneratedOverlayCap()).overriddenBy(core)

        fun merge(vararg lexicons: PinyinLexicon): PinyinLexicon {
            val merged = linkedMapOf<Pair<String, String>, PinyinEntry>()
            lexicons.forEach { lexicon ->
                lexicon.entries.forEach { entry ->
                    val key = entry.code to entry.text
                    val previous = merged[key]
                    if (previous == null || entry.weight > previous.weight) merged[key] = entry
                }
            }
            return PinyinLexicon(merged.values.toList())
        }
    }
}

/**
 * A selection should teach gradually, not override the corpus after one accidental tap. Logarithmic growth
 * gives a useful early signal, caps mature preferences, and makes an immediate revert fully meaningful.
 */
internal fun boundedLearningBoost(count: Int): Int {
    if (count <= 0) return 0
    return (32.0 * (ln(count + 1.0) / ln(2.0))).toInt().coerceAtMost(160)
}

/**
 * Removes full-commit candidates whose text is also offered as a partial.
 *
 * A single character can reach the candidate list twice: librime returns it as an ordinary candidate
 * for the whole input, and the character lane offers the same character as a partial that consumes
 * only its own syllable. The two are not interchangeable — committing the full form consumes the
 * ENTIRE composing text, so tapping 有 for `yourenhua` silently discarded `renhua` and never began a
 * teaching chain (which only starts on a partial pick).
 *
 * Because full candidates are emitted before partials, a later `distinctBy { text }` keeps whichever
 * came first — the destructive one. Dropping the full form here lets the partial survive dedup.
 */
internal fun <T> dropFullFormsAvailableAsPartial(
    full: List<T>,
    partialTexts: Set<String>,
    textOf: (T) -> String,
): List<T> = if (partialTexts.isEmpty()) full else full.filterNot { textOf(it) in partialTexts }

/**
 * Ranks [entries] by [score] (highest first), except that any entry whose text is in [exactWordTexts]
 * is floated ahead of everything else.
 *
 * Those are the words whose dictionary reading is exactly what the user typed. Prefix matching means a
 * finished two-syllable word competes against longer phrases that merely start with the same letters
 * (`nixi` also matches 你係咪, 你係咪呀…), and ranking on weight alone let those heavier phrases win — so
 * a word the user had already typed in full could only be reached by expanding the candidate grid.
 *
 * Extracted from the provider so the ordering is testable without an Android context.
 */
/**
 * Merges two already-ordered candidate lists, taking whichever head scores higher.
 *
 * Both inputs carry an ordering that cost something to compute — the full lane is contextually ranked,
 * the character lane is weight-ordered — so this never re-sorts. Each list's internal order survives
 * exactly; the merge only decides which list contributes the next element. Ties go to [first], keeping
 * the previous behaviour where a full candidate led.
 */
/**
 * Floats candidates whose reading is exactly what was typed ahead of those that merely begin with it.
 *
 * Stable on both sides, so the weight ordering established by [mergeByConfidence] survives inside each
 * group — this decides *which group first*, never the order within one. Anything without a readable code
 * (Zhuyin candidates carry no secondary text) simply counts as non-exact, leaving that profile unchanged.
 */
internal fun <T> exactMatchesFirst(candidates: List<T>, isExact: (T) -> Boolean): List<T> {
    val (exact, rest) = candidates.partition(isExact)
    return if (exact.isEmpty() || rest.isEmpty()) candidates else exact + rest
}

internal fun <T> mergeByConfidence(first: List<T>, second: List<T>, score: (T) -> Double): List<T> {
    if (first.isEmpty()) return second
    if (second.isEmpty()) return first
    val out = ArrayList<T>(first.size + second.size)
    var i = 0
    var j = 0
    while (i < first.size && j < second.size) {
        if (score(second[j]) > score(first[i])) out.add(second[j++]) else out.add(first[i++])
    }
    while (i < first.size) out.add(first[i++])
    while (j < second.size) out.add(second[j++])
    return out
}

internal fun rankExactWordsFirst(
    entries: List<PinyinEntry>,
    exactWordTexts: Set<String>,
    correctedWordTexts: Set<String> = emptySet(),
    score: (PinyinEntry) -> Int,
): List<PinyinEntry> {
    val byScore = compareByDescending<PinyinEntry> { score(it) }
        .thenByDescending(PinyinEntry::weight)
        .thenBy(PinyinEntry::text)
    val comparator = when {
        exactWordTexts.isEmpty() && correctedWordTexts.isEmpty() -> byScore
        correctedWordTexts.isEmpty() ->
            compareByDescending<PinyinEntry> { it.text in exactWordTexts }.then(byScore)
        else ->
            compareByDescending<PinyinEntry> { it.text in exactWordTexts }
                .thenByDescending { it.text in correctedWordTexts }
                .then(byScore)
    }
    return entries.sortedWith(comparator)
}

private val pinyinQwertyPositions: Map<Char, Pair<Double, Double>> = buildMap {
    listOf(
        "qwertyuiop" to 0.0,
        "asdfghjkl" to 0.25,
        "zxcvbnm" to 0.75,
    ).forEachIndexed { row, (letters, offset) ->
        letters.forEachIndexed { column, char -> put(char, (column + offset) to row.toDouble()) }
    }
}

/** Shortest input worth segmenting, mirroring the guard inside [PinyinLexicon.suggestSegmented]. */
/**
 * Longest reading a prefix WORD may have. Eight letters covers every two-syllable word and most
 * three-syllable ones (`dalu`, `wenxue`, `zhongyang`); past that a complete parse usually exists and
 * the full lane handles it anyway.
 */
private const val MAX_PREFIX_WORD_CODE = 8

private const val MIN_SEGMENTED_LENGTH = 4

/** Nearest keys considered a plausible slip for one typed letter. */
private const val MAX_NEIGHBOURS_PER_KEY = 4

/**
 * Squared-distance ceiling for a plausible slip: covers a side-by-side key (1.0), the row above or
 * below (~1.06), and a diagonal reach such as `i`/`k` (2.56) — but not a key two columns away like
 * `p`/`i` (4.0). Without this, taking the four *nearest* keys silently admits distant ones whenever a
 * letter sits at the edge of the keyboard and simply has no close neighbours.
 */
private const val MAX_KEY_SLIP_DISTANCE_SQ = 2.7

/** Hard ceiling on slip variants per lookup, so a long input cannot make typing stutter. */
private const val MAX_KEY_SLIP_VARIANTS = 40

/** Parses kept from each slip variant — we only need its best readings, not a full list. */
private const val PER_VARIANT_PARSES = 2

/**
 * Largest [pinyinEditPenalty] still credible as a finger slip.
 *
 * Set to the spatial budget a neighbouring key costs ([MAX_KEY_SLIP_DISTANCE_SQ] × 70), so an adjacent
 * or diagonal substitution qualifies while a cross-keyboard one like `y`→`z` (penalty 2030) does not.
 * Transpositions (35) and single insertions/deletions (90) stay under it — they are real typo classes
 * regardless of distance.
 */
internal const val MAX_PLAUSIBLE_EDIT_PENALTY = 190

/**
 * The [MAX_NEIGHBOURS_PER_KEY] physically closest keys to each letter, precomputed once.
 *
 * Adjacency is measured on the same geometry the edit penalty uses, so "close" means close in the
 * way that actually causes mistypes: `u`/`i` sit side by side, and `i`/`k` are a row apart.
 */
private val pinyinKeyNeighbours: Map<Char, List<Char>> = pinyinQwertyPositions.keys.associateWith { key ->
    val from = pinyinQwertyPositions.getValue(key)
    pinyinQwertyPositions.entries.asSequence()
        .filter { it.key != key }
        .map { (other, position) ->
            val dx = from.first - position.first
            val dy = from.second - position.second
            other to (dx * dx + dy * dy)
        }
        .filter { it.second <= MAX_KEY_SLIP_DISTANCE_SQ }
        .sortedBy { it.second }
        .take(MAX_NEIGHBOURS_PER_KEY)
        .map { it.first }
        .toList()
}

internal fun neighbourKeys(key: Char): List<Char> = pinyinKeyNeighbours[key].orEmpty()

/** Spatial penalty used to choose between equally plausible one-edit Pinyin corrections. */
internal fun pinyinEditPenalty(typed: String, candidate: String): Int {
    val lengthDifference = typed.length - candidate.length
    if (kotlin.math.abs(lengthDifference) > 1) return 10_000
    if (lengthDifference != 0) return 90

    val mismatches = typed.indices.filter { typed[it] != candidate[it] }
    if (mismatches.size == 2) {
        val first = mismatches[0]
        val second = mismatches[1]
        if (
            second == first + 1 &&
            typed[first] == candidate[second] &&
            typed[second] == candidate[first]
        ) {
            return 35
        }
        return 10_000
    }
    if (mismatches.size != 1) return if (mismatches.isEmpty()) 0 else 10_000

    val index = mismatches.single()
    val from = pinyinQwertyPositions[typed[index]] ?: return 160
    val to = pinyinQwertyPositions[candidate[index]] ?: return 160
    val dx = from.first - to.first
    val dy = from.second - to.second
    return ((dx * dx + dy * dy) * 70.0).toInt().coerceAtLeast(35)
}

/** True when [left] can become [right] with one ordinary edit or one adjacent transposition. */
private fun isWithinOneEdit(left: String, right: String): Boolean {
    val lengthDifference = left.length - right.length
    if (kotlin.math.abs(lengthDifference) > 1) return false

    if (lengthDifference == 0) {
        val mismatches = left.indices.filter { left[it] != right[it] }
        return when (mismatches.size) {
            1 -> true
            2 -> {
                val first = mismatches[0]
                val second = mismatches[1]
                second == first + 1 && left[first] == right[second] && left[second] == right[first]
            }
            else -> false
        }
    }

    val shorter = if (left.length < right.length) left else right
    val longer = if (left.length < right.length) right else left
    var shortIndex = 0
    var longIndex = 0
    var skipped = false
    while (shortIndex < shorter.length && longIndex < longer.length) {
        if (shorter[shortIndex] == longer[longIndex]) {
            shortIndex += 1
            longIndex += 1
        } else {
            if (skipped) return false
            skipped = true
            longIndex += 1
        }
    }
    return true
}

private fun Int?.orZero(): Int = this ?: 0

private fun String.isSingleUnicodeCharacter(): Boolean =
    isNotEmpty() && codePointCount(0, length) == 1

private fun List<PinyinEntry>.lowerBound(query: String): Int {
    var low = 0
    var high = size
    while (low < high) {
        val middle = (low + high).ushr(1)
        if (this[middle].code < query) low = middle + 1 else high = middle
    }
    return low
}

private fun String?.rimeWeightOrDefault(fallback: Int = 500): Int {
    val raw = this?.trim().orEmpty()
    if (raw.isEmpty()) return fallback
    return if (raw.endsWith('%')) {
        // A Rime percentage is a READING SHARE, not a frequency: `蕃 fan2 100%` says 蕃 is always read
        // `fan`, not that 蕃 is common. Read as `share × 10` it put every single-reading rarity at the
        // 1000 ceiling — 蕃 led `fan`, 召 `zhao`, 嘲 `chao`, 豊 `li`, 絡 `luo` in both profiles. The
        // share still orders a character's own readings, so it scales the source's unranked weight.
        val share = (raw.dropLast(1).toDoubleOrNull() ?: 50.0).coerceIn(0.0, 100.0)
        (fallback * share / 100.0).toInt().coerceIn(1, fallback.coerceAtLeast(1))
    } else {
        (raw.toDoubleOrNull()?.toInt() ?: fallback).coerceIn(0, 1000)
    }
}

internal fun normalizePinyin(raw: String): String = raw
    .lowercase()
    .filter { it in 'a'..'z' }
