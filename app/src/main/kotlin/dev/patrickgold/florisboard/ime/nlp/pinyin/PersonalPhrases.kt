/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.nlp.pinyin

import android.content.Context
import dev.patrickgold.florisboard.ime.core.InputProfile
import java.util.concurrent.atomic.AtomicLong

/**
 * The Chinese words somebody adds by hand or teaches by picking, with their reading. They stay on the phone.
 * 國 and 注 share one list, 粵 has its own.
 */
internal object PersonalPhrases {
    const val LEARNING_PREFS = "trilingual_pinyin_learning"
    const val KEY_PREFIX = "personal_phrases:"

    /** Counts every change, so the engine knows when to load the list again. */
    val revision = AtomicLong()

    fun key(profile: InputProfile): String = "$KEY_PREFIX${profile.learningProfile.name}"

    /** Personal phrases (reading → Traditional text) for [profile], sorted by text. */
    fun list(context: Context, profile: InputProfile): List<Pair<String, String>> =
        learning(context).getStringSet(key(profile), emptySet()).orEmpty()
            .mapNotNull { row ->
                val f = row.split('\t', limit = 2)
                if (f.size == 2 && f[0].isNotBlank() && f[1].isNotBlank()) f[0] to f[1] else null
            }
            .sortedBy { it.second }

    /** Adds a phrase ([reading] = toneless Hanyu pinyin, [text] = Traditional). Returns false if invalid. */
    fun add(context: Context, profile: InputProfile, reading: String, text: String): Boolean =
        change(context, profile, remove = null, add = row(reading, text) ?: return false)

    /** Removes the exact ([reading], [text]) phrase for [profile]. */
    fun remove(context: Context, profile: InputProfile, reading: String, text: String) {
        change(context, profile, remove = row(reading, text) ?: return, add = null)
    }

    /** Replaces one phrase by another in a single write. Returns false if either is invalid. */
    fun edit(
        context: Context,
        profile: InputProfile,
        oldReading: String,
        oldText: String,
        newReading: String,
        newText: String,
    ): Boolean = change(
        context, profile,
        remove = row(oldReading, oldText) ?: return false,
        add = row(newReading, newText) ?: return false,
    )

    private fun change(context: Context, profile: InputProfile, remove: String?, add: String?): Boolean {
        if (!profile.learningProfile.usesChineseConversion) return false
        val prefs = learning(context)
        val rows = prefs.getStringSet(key(profile), emptySet()).orEmpty().toMutableSet()
        remove?.let(rows::remove)
        add?.let(rows::add)
        prefs.edit().putStringSet(key(profile), rows).apply()
        revision.incrementAndGet()
        return true
    }

    internal fun row(reading: String, text: String): String? {
        val code = normalizePinyin(reading)
        val t = text.trim().replace('\t', ' ')
        return if (code.isEmpty() || t.isEmpty()) null else "$code\t$t"
    }

    private fun learning(context: Context) = context.getSharedPreferences(LEARNING_PREFS, Context.MODE_PRIVATE)
}
