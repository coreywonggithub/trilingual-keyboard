/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.nlp.pinyin

import android.content.Context
import dev.patrickgold.florisboard.ime.core.InputProfile
import kotlin.math.ln

/**
 * Small, local context model layered on top of the conversion engine.
 *
 * The conversion engine answers "what can this spelling mean?". This model answers "which of those
 * meanings fits what was just written?". 國 and 注 deliberately share one namespace; 粵 is isolated.
 * Only bounded transition counters are retained. Complete messages are never stored.
 */
internal class ChineseContextModel(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun precedingContext(textBeforeSelection: String, composingText: String): String {
        val committed = textBeforeSelection.removeSuffix(composingText)
        return contextTail(committed)
    }

    fun boost(profile: InputProfile, preceding: String, candidate: String): Int {
        if (preceding.isEmpty() || candidate.isEmpty()) return 0
        val canonical = profile.learningProfile
        var best = 0
        for (suffix in contextSuffixes(preceding)) {
            val count = prefs.getInt(localKey(canonical, suffix, candidate), 0)
            best = maxOf(best, contextualTransitionBoost(count, suffix.codePointCount(0, suffix.length)))
        }
        return best
    }

    fun learn(profile: InputProfile, preceding: String, candidate: String) {
        if (preceding.isEmpty() || candidate.isBlank()) return
        val canonical = profile.learningProfile
        val normalizedCandidate = candidate.take(MAX_CANDIDATE_CHARS)
        val edit = prefs.edit()
        contextSuffixes(preceding).forEach { suffix ->
            val key = localKey(canonical, suffix, normalizedCandidate)
            edit.putInt(key, (prefs.getInt(key, 0) + 1).coerceAtMost(MAX_COUNT))
        }
        edit.apply()
    }

    fun nextCandidates(profile: InputProfile, preceding: String, maxCount: Int): List<ContextPrediction> {
        if (preceding.isEmpty() || maxCount <= 0) return emptyList()
        val canonical = profile.learningProfile
        val suffixes = contextSuffixes(preceding).toSet()
        if (suffixes.isEmpty()) return emptyList()
        val counts = linkedMapOf<String, Int>()
        prefs.all.forEach { (key, value) ->
            if (value !is Int || value <= 0) return@forEach
            val record = parseKey(key) ?: return@forEach
            if (record.profile != canonical || record.previous !in suffixes) return@forEach
            counts[record.next] = (counts[record.next] ?: 0) + value
        }
        return counts.entries.asSequence()
            .sortedWith(compareByDescending<Map.Entry<String, Int>>(Map.Entry<String, Int>::value).thenBy { it.key })
            .take(maxCount)
            .map { ContextPrediction(it.key, it.value) }
            .toList()
    }

    private data class StoredKey(
        val profile: InputProfile,
        val previous: String,
        val next: String,
    )

    private fun parseKey(key: String): StoredKey? {
        if (!key.startsWith(LOCAL_PREFIX)) return null
        val fields = key.removePrefix(LOCAL_PREFIX).split(SEPARATOR, limit = 3)
        if (fields.size != 3) return null
        val profile = runCatching { InputProfile.valueOf(fields[0]) }.getOrNull()
            ?.learningProfile ?: return null
        if (fields[1].isEmpty() || fields[2].isEmpty()) return null
        return StoredKey(profile, fields[1], fields[2])
    }

    private fun localKey(profile: InputProfile, previous: String, next: String): String =
        "$LOCAL_PREFIX${profile.learningProfile.name}$SEPARATOR$previous$SEPARATOR$next"

    companion object {
        private const val PREFS = "trilingual_chinese_context_v1"
        private const val LOCAL_PREFIX = "local:"
        private const val SEPARATOR = '\u001f'
        private const val MAX_COUNT = 10_000
        private const val MAX_CANDIDATE_CHARS = 32
    }
}

internal data class ContextPrediction(val text: String, val count: Int)

/**
 * Keeps only the active clause. Newlines and sentence punctuation are strong boundaries; spaces are
 * retained because Chinese frequently code-switches with English acronyms.
 */
internal fun contextTail(text: String, maxCodePoints: Int = 12): String {
    val boundary = text.indexOfLast { it == '\n' || it == '\r' || it in "。！？!?；;" }
    val clause = text.substring(boundary + 1).trimStart().trimEnd()
    if (clause.isEmpty()) return ""
    val count = clause.codePointCount(0, clause.length)
    if (count <= maxCodePoints) return clause
    val start = clause.offsetByCodePoints(0, count - maxCodePoints)
    return clause.substring(start)
}

/** Long suffixes carry more information while shorter suffixes prevent the model from becoming sparse. */
internal fun contextSuffixes(context: String): List<String> {
    if (context.isEmpty()) return emptyList()
    val cpCount = context.codePointCount(0, context.length)
    return listOf(4, 2, 1).mapNotNull { length ->
        if (cpCount < length) return@mapNotNull null
        context.substring(context.offsetByCodePoints(0, cpCount - length))
    }.distinct()
}

internal fun contextualTransitionBoost(count: Int, contextLength: Int): Int {
    if (count <= 0) return 0
    val evidence = (72.0 * (ln(count + 1.0) / ln(2.0))).toInt()
    val specificity = (contextLength.coerceIn(1, 4) - 1) * 28
    return (evidence + specificity).coerceAtMost(520)
}
