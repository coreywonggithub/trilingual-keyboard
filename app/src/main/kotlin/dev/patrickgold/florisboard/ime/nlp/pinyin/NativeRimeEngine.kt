/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.ime.nlp.pinyin

import android.content.Context
import android.util.Log
import dev.patrickgold.florisboard.ime.core.InputProfile
import java.io.File
import java.io.FileOutputStream

internal object NativeRimeBridge {
    val isAvailable: Boolean = runCatching {
        System.loadLibrary("trilingual_rime")
        true
    }.getOrElse {
        Log.i("NativeRime", "Native librime is unavailable; using Kotlin fallback", it)
        false
    }

    external fun nativeInitialize(sharedDir: String, userDir: String): Boolean
    external fun nativeQuery(schemaId: String, input: String, limit: Int): Array<String>
    external fun nativeLearn(schemaId: String, input: String, selectedText: String, limit: Int): Boolean
    external fun nativeFinalize()
}

/**
 * Owns the app-private Rime deployment and presents the same toneless Pinyin query to two schemas.
 *
 * Zhuyin is decoded to Pinyin by [ZhuyinCodec] first, then shares the Mandarin Rime user dictionary.
 * Cantonese has its own schema/user dictionary, so colloquial phrase ranking never contaminates 國/注.
 */
internal class NativeRimeEngine(private val context: Context) {
    @Volatile private var ready = false

    fun initialize(): Boolean {
        if (ready) return true
        if (!NativeRimeBridge.isAvailable) return false
        return synchronized(this) {
            if (ready) return@synchronized true
            runCatching {
                val root = File(context.filesDir, "rime")
                val shared = File(root, "shared").apply { mkdirs() }
                val user = File(root, "user").apply { mkdirs() }
                prepareSharedData(shared)
                NativeRimeBridge.nativeInitialize(shared.absolutePath, user.absolutePath)
            }.onFailure { Log.e("NativeRime", "Unable to initialize native Rime", it) }
                .getOrDefault(false)
                .also { ready = it }
        }
    }

    fun query(profile: InputProfile, pinyin: String, limit: Int): List<String> {
        if (!ready || pinyin.isEmpty() || limit <= 0) return emptyList()
        return runCatching {
            NativeRimeBridge.nativeQuery(schema(profile), pinyin, limit)
                .asSequence()
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
                .toList()
        }.onFailure { Log.w("NativeRime", "Native query failed", it) }
            .getOrDefault(emptyList())
    }

    fun learn(profile: InputProfile, pinyin: String, selectedText: String) {
        if (!ready || pinyin.isEmpty() || selectedText.isEmpty()) return
        runCatching {
            NativeRimeBridge.nativeLearn(schema(profile), pinyin, selectedText, 128)
        }.onFailure { Log.w("NativeRime", "Unable to teach native Rime", it) }
    }

    fun destroy() {
        if (!ready) return
        synchronized(this) {
            if (ready) runCatching(NativeRimeBridge::nativeFinalize)
            ready = false
        }
    }

    private fun schema(profile: InputProfile): String = when (profile.learningProfile) {
        InputProfile.CANTONESE -> "trilingual_cantonese_native"
        else -> "trilingual_mandarin_native"
    }

    private fun prepareSharedData(shared: File) {
        val versionFile = File(shared, ".trilingual-rime-data-version")
        if (versionFile.readTextOrEmpty() == DATA_VERSION) return

        copyAsset(TrilingualPinyinProvider.TERRA_PINYIN_ASSET, File(shared, "terra_pinyin.dict.yaml"))
        // Filtered, not copied. This table is imported by BOTH native dictionaries, and it carries 38
        // pure-ASCII entries (`w`→w, `T`→t, `A`→a, each weight 450). librime was doing its job
        // faithfully: `table_translator` matched the leading `w` of `wenxuejiang` against a real
        // dictionary row, composed it, and returned it — whereupon our side stamped it with the query's
        // code and a synthetic weight, and it landed second in the row. The echo was never librime
        // inventing anything; it was us feeding it junk and being surprised it ate it.
        copyDictAssetWithoutLatinEntries(
            TrilingualPinyinProvider.MODERN_TRADITIONAL_ASSET,
            File(shared, "trilingual_cc_cedict_modern_traditional.dict.yaml"),
        )
        writeOverlay(
            TrilingualPinyinProvider.MANDARIN_ASSET,
            File(shared, "trilingual_mandarin_overlay.dict.yaml"),
            "trilingual_mandarin_overlay",
        )
        writeOverlay(
            TrilingualPinyinProvider.CANTONESE_ASSET,
            File(shared, "trilingual_cantonese_overlay.dict.yaml"),
            "trilingual_cantonese_overlay",
        )
        File(shared, "default.yaml").writeText(DEFAULT_YAML, Charsets.UTF_8)
        File(shared, "trilingual_mandarin_native.dict.yaml").writeText(MANDARIN_DICT_YAML, Charsets.UTF_8)
        File(shared, "trilingual_cantonese_native.dict.yaml").writeText(CANTONESE_DICT_YAML, Charsets.UTF_8)
        File(shared, "trilingual_mandarin_native.schema.yaml").writeText(
            schemaYaml("trilingual_mandarin_native", "國語智慧拼音", "trilingual_mandarin_native"),
            Charsets.UTF_8,
        )
        File(shared, "trilingual_cantonese_native.schema.yaml").writeText(
            schemaYaml("trilingual_cantonese_native", "粵語漢拼", "trilingual_cantonese_native"),
            Charsets.UTF_8,
        )
        versionFile.writeText(DATA_VERSION, Charsets.UTF_8)
    }

    /**
     * Copies a Rime dictionary asset, dropping entries whose TEXT is entirely ASCII.
     *
     * Rime's format is `text<TAB>code<TAB>weight`, so the first field is what would be committed. A
     * pure-Latin one is never a Chinese reading — the same law already applied to our own segmenter
     * (v156) and prefix-word lane (v158). Applying it here removes the cause rather than the symptom:
     * librime cannot echo a row it was never given. Mixed entries (AA制, A菜) are kept, since those are
     * real words. Header and comment lines carry no tab and pass through untouched.
     */
    private fun copyDictAssetWithoutLatinEntries(asset: String, output: File) {
        context.assets.open(asset).bufferedReader(Charsets.UTF_8).use { reader ->
            output.bufferedWriter(Charsets.UTF_8).use { writer ->
                reader.forEachLine { line ->
                    if (!isPureLatinDictEntry(line)) {
                        writer.appendLine(line)
                    }
                }
            }
        }
    }

    private fun copyAsset(asset: String, output: File) {
        context.assets.open(asset).use { input ->
            FileOutputStream(output).use { stream -> input.copyTo(stream) }
        }
    }

    /** Converts the app's code→text→weight TSV into Rime's text→code→weight dictionary format. */
    private fun writeOverlay(asset: String, output: File, name: String) {
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.appendLine("# Rime dictionary generated from Trilingual Keyboard")
            writer.appendLine("---")
            writer.appendLine("name: $name")
            writer.appendLine("version: \"$DATA_VERSION\"")
            writer.appendLine("sort: by_weight")
            writer.appendLine("...")
            context.assets.open(asset).bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { raw ->
                    if (raw.isBlank() || raw.startsWith('#')) return@forEach
                    val fields = raw.split('\t')
                    if (fields.size == 3) {
                        writer.append(fields[1]).append('\t')
                            .append(fields[0]).append('\t')
                            .append(fields[2]).appendLine()
                    }
                }
            }
        }
    }

    private fun File.readTextOrEmpty(): String =
        if (isFile) runCatching { readText(Charsets.UTF_8) }.getOrDefault("") else ""

    companion object {
        // Bumped whenever the materialised Rime data changes shape; prepareSharedData short-circuits on
        // an unchanged version, so a fix to the dictionary does not reach an existing install without it.
        private const val DATA_VERSION = "2026.09.08.1"

        /**
         * True for a dictionary row whose committed text is entirely ASCII. Header/comment lines have no
         * tab and are never entries, so they are always kept.
         */
        internal fun isPureLatinDictEntry(line: String): Boolean {
            val text = line.substringBefore('\t', missingDelimiterValue = "")
            return text.isNotEmpty() && text.all { it.code < 128 }
        }
        private val DEFAULT_YAML = """
            config_version: "1"
            schema_list:
              - schema: trilingual_mandarin_native
              - schema: trilingual_cantonese_native
        """.trimIndent() + "\n"

        private val MANDARIN_DICT_YAML = """
            ---
            name: trilingual_mandarin_native
            version: "$DATA_VERSION"
            sort: by_weight
            use_preset_vocabulary: true
            import_tables:
              - terra_pinyin
              - trilingual_cc_cedict_modern_traditional
              - trilingual_mandarin_overlay
            ...
        """.trimIndent() + "\n"

        private val CANTONESE_DICT_YAML = """
            ---
            name: trilingual_cantonese_native
            version: "$DATA_VERSION"
            sort: by_weight
            use_preset_vocabulary: true
            import_tables:
              - terra_pinyin
              - trilingual_cc_cedict_modern_traditional
              - trilingual_cantonese_overlay
            ...
        """.trimIndent() + "\n"

        private fun schemaYaml(id: String, name: String, dictionary: String): String = """
            schema:
              schema_id: $id
              name: $name
              version: "$DATA_VERSION"
            switches:
              - name: ascii_mode
                reset: 0
                states: [ 中文, English ]
            engine:
              processors:
                - speller
                - selector
                - navigator
                - express_editor
              segmentors:
                - abc_segmentor
                - fallback_segmentor
              translators:
                - table_translator
              filters:
                - uniquifier
            speller:
              alphabet: abcdefghijklmnopqrstuvwxyz
              delimiter: " '"
            translator:
              dictionary: $dictionary
              enable_completion: true
              enable_sentence: true
              enable_user_dict: true
              enable_encoder: true
              encode_commit_history: true
              max_phrase_length: 12
        """.trimIndent() + "\n"
    }
}
