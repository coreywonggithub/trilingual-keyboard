/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.nlp.pinyin

import java.io.Reader

internal data class ZhuyinPart(
    val source: String,
    val pinyin: String,
)

internal data class ZhuyinDecoding(val parts: List<ZhuyinPart>) {
    val pinyin: String = parts.joinToString(separator = "") { it.pinyin }

    /** Returns the still-uncommitted Zhuyin only when [prefix] ends at a syllable boundary. */
    fun remainingAfterPinyinPrefix(prefix: String): String? {
        var consumed = ""
        parts.forEachIndexed { index, part ->
            consumed += part.pinyin
            if (consumed == prefix) {
                return parts.drop(index + 1).joinToString(separator = "") { it.source }
            }
            if (!prefix.startsWith(consumed)) return null
        }
        return if (prefix == consumed) "" else null
    }
}

/** Small, deterministic bridge from standard Taiwanese Zhuyin input to the local Pinyin index. */
internal class ZhuyinCodec private constructor(
    private val syllables: Map<String, List<String>>,
) {
    companion object {
        val toneMarks = setOf('ˉ', 'ˊ', 'ˇ', 'ˋ', '˙')

        private val daqianHints = mapOf(
            'ㄅ' to "1", 'ㄉ' to "2", 'ˇ' to "3", 'ˋ' to "4", 'ㄓ' to "5",
            'ˊ' to "6", '˙' to "7", 'ㄚ' to "8", 'ㄞ' to "9", 'ㄢ' to "0",
            'ㄆ' to "q", 'ㄊ' to "w", 'ㄍ' to "e", 'ㄐ' to "r", 'ㄔ' to "t",
            'ㄗ' to "y", 'ㄧ' to "u", 'ㄛ' to "i", 'ㄟ' to "o", 'ㄣ' to "p",
            'ㄇ' to "a", 'ㄋ' to "s", 'ㄎ' to "d", 'ㄑ' to "f", 'ㄕ' to "g",
            'ㄘ' to "h", 'ㄨ' to "j", 'ㄜ' to "k", 'ㄠ' to "l", 'ㄤ' to ";",
            'ㄈ' to "z", 'ㄌ' to "x", 'ㄏ' to "c", 'ㄒ' to "v", 'ㄖ' to "b",
            'ㄙ' to "n", 'ㄩ' to "m", 'ㄝ' to ",", 'ㄡ' to ".", 'ㄥ' to "/",
            'ㄦ' to "-",
        )

        fun isToneMark(char: Char): Boolean = char in toneMarks

        fun isCompositionChar(char: Char): Boolean = char in '\u3105'..'\u3129' || isToneMark(char)

        fun daqianHintFor(code: Int): String? = daqianHints[code.toChar()]

        fun parse(reader: Reader): ZhuyinCodec {
            val rows = linkedMapOf<String, List<String>>()
            reader.forEachLine { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith('#')) return@forEachLine
                val fields = line.split('\t')
                if (fields.size != 2) return@forEachLine
                val zhuyin = fields[0].trim()
                val pinyin = fields[1].split(' ').map(String::trim).filter(String::isNotEmpty)
                if (zhuyin.isNotEmpty() && pinyin.isNotEmpty()) rows[zhuyin] = pinyin
            }
            return ZhuyinCodec(rows)
        }
    }

    fun decode(raw: String, maxVariants: Int = 16): List<ZhuyinDecoding> {
        if (raw.isEmpty() || raw.any { !isCompositionChar(it) } || maxVariants <= 0) return emptyList()

        val groups = mutableListOf<Pair<String, Char?>>()
        var symbols = StringBuilder()
        var leadingTone: Char? = null
        raw.forEach { char ->
            if (isToneMark(char)) {
                if (symbols.isEmpty()) {
                    leadingTone = char
                } else {
                    groups += symbols.toString() to char
                    symbols = StringBuilder()
                }
            } else {
                if (leadingTone != null) {
                    // Neutral tone is conventionally printed before a syllable. Remember it as the
                    // boundary marker for the next symbol group; decoding itself remains toneless.
                    if (groups.isNotEmpty() && groups.last().second == null) {
                        val previous = groups.removeLast()
                        groups += previous.first to leadingTone
                    }
                    leadingTone = null
                }
                symbols.append(char)
            }
        }
        if (symbols.isNotEmpty()) groups += symbols.toString() to leadingTone
        if (groups.isEmpty()) return emptyList()

        var variants = listOf(emptyList<ZhuyinPart>())
        groups.forEach { (group, tone) ->
            val decodedGroup = decodeSymbols(group, maxVariants)
            if (decodedGroup.isEmpty()) return emptyList()
            variants = buildList {
                variants.forEach { prefix ->
                    decodedGroup.forEach { suffix ->
                        if (size >= maxVariants) return@buildList
                        val toned = if (tone == null) {
                            suffix
                        } else {
                            suffix.dropLast(1) + suffix.last().copy(source = suffix.last().source + tone)
                        }
                        add(prefix + toned)
                    }
                }
            }
        }
        return variants.map(::ZhuyinDecoding).distinctBy { it.pinyin }.take(maxVariants)
    }

    /**
     * Daqian equivalent of the Pinyin one-edit fallback. Exact valid input always wins; correction is
     * attempted only after the composition is at least two symbols long and cannot be decoded at all.
     * This prevents a half-entered syllable from jumping around while still repairing insertion,
     * deletion, substitution, and adjacent-transposition mistakes.
     */
    fun decodeWithTypoCorrection(raw: String, maxVariants: Int = 16): List<ZhuyinDecoding> {
        val exact = decode(raw, maxVariants)
        if (exact.isNotEmpty() || raw.length < 2 || raw.any { !isCompositionChar(it) }) return exact

        val symbols = syllables.keys.asSequence().flatMap(String::asSequence).distinct().toList()
        val candidates = linkedMapOf<String, Int>()
        fun offer(value: String, penalty: Int) {
            if (value != raw && value.isNotEmpty()) {
                val previous = candidates[value]
                if (previous == null || penalty < previous) candidates[value] = penalty
            }
        }

        raw.indices.forEach { index ->
            offer(raw.removeRange(index, index + 1), 100)
            symbols.forEach { replacement ->
                if (replacement != raw[index]) {
                    val distance = daqianDistance(raw[index], replacement)
                    offer(raw.replaceRange(index, index + 1, replacement.toString()), 60 + (distance * 20).toInt())
                }
            }
            if (index + 1 < raw.length && raw[index] != raw[index + 1]) {
                val swapped = raw.toCharArray().also {
                    val previous = it[index]
                    it[index] = it[index + 1]
                    it[index + 1] = previous
                }.concatToString()
                offer(swapped, 45)
            }
        }
        for (index in 0..raw.length) {
            symbols.forEach { inserted ->
                offer(raw.substring(0, index) + inserted + raw.substring(index), 100)
            }
        }

        return candidates.entries.asSequence()
            .sortedWith(compareBy<Map.Entry<String, Int>>(Map.Entry<String, Int>::value).thenBy { it.key })
            .flatMap { (candidate, _) -> decode(candidate, maxVariants).asSequence() }
            .distinctBy(ZhuyinDecoding::pinyin)
            .take(maxVariants)
            .toList()
    }

    /**
     * Probability-like weights for the next legal Daqian symbol in the current syllable. These are
     * intentionally conservative structural weights, not a second language model: they only help a
     * borderline tap prefer a symbol that can complete a real Mandarin syllable.
     */
    /**
     * Real weight per Zhuyin syllable, borrowed from the Mandarin lexicon via each syllable's Pinyin
     * spelling. Empty until [attachWeights] runs, in which case every syllable counts 1.0 as before.
     */
    @Volatile private var syllableWeights: Map<String, Double> = emptyMap()

    /**
     * Gives each syllable the weight of the vocabulary that actually starts with it.
     *
     * ㄅㄚ and `ba` are the same sound written two ways — one in Roman letters, one in stripped-down
     * Chinese character elements — so they should carry the same evidence. Before this, the next-symbol
     * model counted syllable *types*: ㄅㄚ (everywhere) and ㄅㄛ (rare) each contributed exactly 1.0,
     * which measures what is structurally possible rather than what is likely. That number is then
     * multiplied by `AdaptiveTouchModel.LAMBDA` and can override a clean tap — the same shape as the
     * `j`→`n` flips in 國, except 注 had no frequency behind it at all.
     *
     * Computed once over the fixed 419-syllable table, so the input path stays a map lookup.
     */
    fun attachWeights(weightOfPinyin: (String) -> Int) {
        syllableWeights = syllables.entries.associate { (syllable, spellings) ->
            val best = spellings.maxOfOrNull(weightOfPinyin) ?: 0
            syllable to best.coerceAtLeast(1).toDouble()
        }
    }

    fun nextSymbolWeights(raw: String): Map<Int, Double> {
        if (raw.isEmpty() || raw.any { !isCompositionChar(it) } || isToneMark(raw.last())) return emptyMap()
        val current = raw.substringAfterLastTone()
        if (current.isEmpty()) return emptyMap()
        val counts = linkedMapOf<Int, Double>()
        val weights = syllableWeights
        syllables.keys.forEach { syllable ->
            if (syllable.startsWith(current) && syllable.length > current.length) {
                val code = syllable[current.length].code
                counts[code] = (counts[code] ?: 0.0) + (weights[syllable] ?: 1.0)
            }
        }
        val total = counts.values.sum()
        return if (total <= 0.0) emptyMap() else counts.mapValues { it.value / total }
    }

    private fun decodeSymbols(symbols: String, maxVariants: Int): List<List<ZhuyinPart>> {
        val memo = mutableMapOf<Int, List<List<ZhuyinPart>>>()
        fun from(index: Int): List<List<ZhuyinPart>> {
            if (index == symbols.length) return listOf(emptyList())
            memo[index]?.let { return it }
            val decoded = buildList {
                val longest = minOf(3, symbols.length - index)
                for (length in longest downTo 1) {
                    val source = symbols.substring(index, index + length)
                    val readings = syllables[source].orEmpty()
                    readings.forEach { pinyin ->
                        from(index + length).forEach { rest ->
                            if (size < maxVariants) add(listOf(ZhuyinPart(source, pinyin)) + rest)
                        }
                    }
                }
            }
            return decoded.also { memo[index] = it }
        }
        return from(0)
    }

    private fun String.substringAfterLastTone(): String {
        val boundary = indexOfLast(::isToneMark)
        return if (boundary < 0) this else substring(boundary + 1)
    }

    private fun daqianDistance(first: Char, second: Char): Double {
        val a = daqianPosition(first) ?: return 4.0
        val b = daqianPosition(second) ?: return 4.0
        val dx = a.first - b.first
        val dy = a.second - b.second
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun daqianPosition(symbol: Char): Pair<Double, Double>? {
        val hint = daqianHints[symbol]?.singleOrNull() ?: return null
        val rows = listOf(
            "1234567890-" to 0.0,
            "qwertyuiop" to 0.25,
            "asdfghjkl;" to 0.5,
            "zxcvbnm,./" to 0.75,
        )
        rows.forEachIndexed { row, (keys, offset) ->
            val column = keys.indexOf(hint)
            if (column >= 0) return (column + offset) to row.toDouble()
        }
        return null
    }
}
