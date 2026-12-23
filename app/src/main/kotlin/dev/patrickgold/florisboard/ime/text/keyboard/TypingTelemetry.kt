/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.text.keyboard

import android.content.Context
import dev.patrickgold.florisboard.BuildConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Slice 1 of the self-tuning touch pipeline: a persistent, local edit-timeline logger.
 *
 * Rationale (vs. only inspecting final text): the corrections — backspaces, abandoned words, suggestion picks —
 * are exactly the evidence of where the keyboard mis-decoded a tap, and the final sentence has destroyed them.
 * We therefore record the raw event stream (taps + commits + deletes + suggestion picks) to a per-day JSONL file
 * in the app's private storage. An offline miner reconstructs the document through time, extracts high-confidence
 * motor-error samples (tap X,Y that was corrected to letter L), and a counterfactual-replay harness only ships a
 * new touch model if it reduces corrections on held-out sessions.
 *
 * PRIVACY: hard-disabled in password / incognito / no-personalized-learning fields ([setFieldContext] passes
 * `capture=false`), never leaves the device on its own, is capped to [RETENTION_DAYS] days, and the readable text
 * is meant to be discarded after the nightly pass (only learned statistics are kept). All file IO happens on a
 * single background thread so the input path is never blocked.
 */
object TypingTelemetry {
    private const val DIR = "telemetry"
    private const val RETENTION_DAYS = 7
    private const val MAX_FILE_BYTES = 8L * 1024 * 1024 // per-day cap; stop appending past this

    /**
     * Log schema version, stamped into every file as a `meta` record.
     *
     * v3 changes the meaning of the trace's evidence field to the *net* count a bias is actually based
     * on, so a report cannot compare it against a v2 capture unnoticed. v2 added the per-key decision
     * trace, delete payloads and this stamp. It exists because v1 had no
     * version marker: `alt`/`margin` appeared mid-capture, an offline pass could not tell which days
     * could answer which question, and pooling the two produced a confident wrong answer. A reader that
     * knows the schema can refuse to average across a change instead of silently doing it.
     */
    private const val SCHEMA_VERSION = 3

    /**
     * One key's contribution to a tap decision, exactly as the decoder computed it.
     *
     * Recording the terms rather than the outcome is the whole point: with only the winner and the
     * margin, the personal bias has to be recovered offline by subtracting reconstructed spatial and
     * language terms, and that reconstruction needs the neighbour's geometry — which the log did not
     * carry, so cross-row neighbours could not be analysed at all.
     */
    data class KeyScore(
        val code: Int,
        val spatial: Double,
        val language: Double,
        val personal: Double,
        val evidence: Int,
    )

    // Master switch from prefs; ANDed with per-field capture eligibility (password/incognito → false).
    @Volatile private var prefEnabled: Boolean = false
    @Volatile private var fieldCapture: Boolean = false

    /** Whether an event may be written to the log. */
    private val active: Boolean get() = prefEnabled && fieldCapture

    /**
     * Whether the correction bookkeeping behind [PersonalTouchModel] may run.
     *
     * Deliberately NOT [active]. `recordCorrection` is reachable only from [tap], so gating it on the
     * logging pref meant switching off a diagnostic also switched off the keyboard's adaptation —
     * silently, with no crash and no log line. Observed once: telemetry went quiet and
     * the touch model stopped learning for a week without anything indicating it.
     *
     * [fieldCapture] is the correct gate here and stays: a password, incognito or
     * no-personalized-learning field must teach nothing, which is what incognito means.
     */
    private val mayLearn: Boolean get() = fieldCapture

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "typing-telemetry").apply { isDaemon = true } }
    @Volatile private var baseDir: File? = null
    @Volatile private var currentDay: String = ""
    @Volatile private var writer: java.io.Writer? = null
    @Volatile private var bytesInDay: Long = 0L
    @Volatile private var lastTapEvidence: TapEvidence? = null
    @Volatile private var pendingCorrection: TapEvidence? = null
    @Volatile private var lastCandidateRow: String = ""

    // `box` rides along so a correction can be told apart from the undo of the model's own flip: if the
    // retyped letter is the key the finger originally hit, the flip was wrong and the bias behind it
    // should be retracted, not mirrored.
    // `dx`/`dy` are where inside the box key the finger landed, in key widths/heights from the centre.
    // Without them a correction cannot be told apart from an edit that merely swapped in an adjacent
    // letter, and the model learns a confusion from a tap that was moving the other way.
    private data class TapEvidence(
        val timestamp: Long,
        val resolved: Int,
        val box: Int,
        val dx: Float,
        val dy: Float,
    )

    /** Called once from the IME service. Safe to call again; only the first non-null context wins. */
    fun init(context: Context) {
        PersonalTouchModel.init(context)
        if (baseDir != null) return
        // Written to the app's EXTERNAL files dir so the logs can actually be retrieved. `filesDir` is
        // app-private, and a release build is not debuggable, so `adb` cannot read it — data collected
        // there is only theoretically available. This location needs no permission, is still scoped to
        // this app, and is removed when the app is uninstalled.
        val external = runCatching { context.getExternalFilesDir(null) }.getOrNull()
        val dir = File(external ?: context.filesDir, DIR)
        val legacy = File(context.filesDir, DIR)
        io.execute {
            runCatching {
                dir.mkdirs()
                if (external != null && legacy.isDirectory && legacy != dir) {
                    migrateLegacyFiles(legacy, dir)
                }
                baseDir = dir
                pruneOldFiles(dir)
            }
        }
    }

    /** Moves previously-captured days out of app-private storage so nothing recorded is stranded. */
    private fun migrateLegacyFiles(from: File, to: File) {
        from.listFiles { f -> f.name.startsWith("events-") && f.name.endsWith(".jsonl") }?.forEach { file ->
            val target = File(to, file.name)
            runCatching {
                if (target.exists()) {
                    // Same day captured in both places — append rather than lose either side.
                    target.appendBytes(file.readBytes())
                    file.delete()
                } else if (!file.renameTo(target)) {
                    file.copyTo(target, overwrite = true)
                    file.delete()
                }
            }
        }
    }

    fun setPrefEnabled(enabled: Boolean) { prefEnabled = enabled }

    /**
     * Called on every start-input-view. [capture] must be false for password / incognito / no-personalized-learning
     * fields. Emits a lightweight FIELD marker (app package + field kind + orientation) so the miner can bucket
     * sessions by posture/app without ever reading the field's contents.
     */
    fun setFieldContext(capture: Boolean, pkg: String, fieldKind: String, orientation: Int) {
        fieldCapture = capture
        lastTapEvidence = null
        pendingCorrection = null
        lastCandidateRow = ""
        if (!active) return
        emit(buildString {
            append("{\"t\":").append(System.currentTimeMillis())
            append(",\"ev\":\"field\",\"pkg\":").appendJsonString(pkg)
            append(",\"kind\":").appendJsonString(fieldKind)
            append(",\"orient\":").append(orientation).append('}')
        })
    }

    /**
     * A single decoded tap. [bx],[by] are the raw pointer coordinates; [box] is the geometric box-hit letter and
     * [resolved] the letter after the adaptive model (they differ on a flip). Key touch bounds are recorded so the
     * miner can compute the in-key offset and per-key covariance. [cands] is the live language-model next-letter
     * distribution at tap time (letter code -> weight). All codes are lowercase a..z; non-letter taps are skipped
     * by the caller.
     */
    fun tap(
        bx: Float, by: Float,
        box: Int, resolved: Int,
        keyLeft: Float, keyTop: Float, keyRight: Float, keyBottom: Float,
        cands: Map<Int, Double>,
        runnerUp: Int = 0,
        runnerUpMargin: Float = Float.NaN,
        scores: List<KeyScore> = emptyList(),
    ) {
        if (!mayLearn) return
        val timestamp = System.currentTimeMillis()
        pendingCorrection?.let { previous ->
            if (
                timestamp - previous.timestamp <= CORRECTION_WINDOW_MS &&
                previous.resolved != resolved
            ) {
                PersonalTouchModel.recordCorrection(
                    previous.resolved, resolved, previous.box, previous.dx, previous.dy,
                )
            }
        }
        pendingCorrection = null
        val keyWidth = keyRight - keyLeft
        val keyHeight = keyBottom - keyTop
        lastTapEvidence = TapEvidence(
            timestamp = timestamp,
            resolved = resolved,
            box = box,
            dx = if (keyWidth > 0f) (bx - (keyLeft + keyRight) / 2f) / keyWidth else Float.NaN,
            dy = if (keyHeight > 0f) (by - (keyTop + keyBottom) / 2f) / keyHeight else Float.NaN,
        )
        // Adaptation is up to date either way; only the log is optional past this point.
        if (!active) return
        val line = buildString {
            append("{\"t\":").append(timestamp)
            append(",\"ev\":\"tap\",\"bx\":").append(f(bx)).append(",\"by\":").append(f(by))
            append(",\"box\":\"").append(box.toChar()).append('"')
            append(",\"key\":\"").append(resolved.toChar()).append('"')
            append(",\"flip\":").append(box != resolved)
            append(",\"kl\":").append(f(keyLeft)).append(",\"kt\":").append(f(keyTop))
            append(",\"kr\":").append(f(keyRight)).append(",\"kb\":").append(f(keyBottom))
            if (cands.isNotEmpty()) {
                append(",\"cand\":[")
                var first = true
                for ((c, w) in cands.entries.sortedByDescending { it.value }.take(4)) {
                    if (c < 'a'.code || c > 'z'.code) continue
                    if (!first) append(',')
                    append("[\"").append(c.toChar()).append("\",").append(f(w.toFloat())).append(']')
                    first = false
                }
                append(']')
            }
            // The strongest neighbour that did NOT win, and by how much it lost. Without this the
            // discarded alternative leaves no trace, and "was the intended letter the runner-up?" —
            // the question that decides whether deferring the decision would help — is unanswerable.
            if (runnerUp in 'a'.code..'z'.code) {
                append(",\"alt\":\"").append(runnerUp.toChar()).append('"')
                if (!runnerUpMargin.isNaN()) append(",\"margin\":").append(f(runnerUpMargin))
            }
            // Every key the decoder weighed, with its three terms and the evidence behind the personal
            // one. This is what makes a flip explainable without inference: the box key's own terms are
            // in here too, so the comparison the decoder actually made is reproducible offline.
            if (scores.isNotEmpty()) {
                append(",\"score\":[")
                var firstScore = true
                for (entry in scores) {
                    if (!firstScore) append(',')
                    append("[\"").append(entry.code.toChar()).append("\",")
                    append(g(entry.spatial)).append(',')
                    append(g(entry.language)).append(',')
                    append(g(entry.personal)).append(',')
                    append(entry.evidence).append(']')
                    firstScore = false
                }
                append(']')
            }
            append('}')
        }
        emit(line)
    }

    /**
     * The candidate row as displayed, for the composing text that produced it.
     *
     * A ranking bug is a statement about what a candidate *beat*, and the pick record only says what
     * won — which is why these defects have historically needed a screenshot to see at all. Recording
     * the visible order makes them readable from an ordinary session. Deduplicated against the last
     * row emitted, so an unchanged row costs nothing while assembly runs on every keystroke.
     */
    fun candidateRow(composing: String, texts: List<String>, profile: String = "") {
        if (!active || texts.isEmpty()) return
        val shown = texts.take(MAX_ROW_CANDIDATES)
        val signature = profile + '\u0000' + composing + '\u0000' + shown.joinToString("\u0000")
        if (signature == lastCandidateRow) return
        lastCandidateRow = signature
        emit(buildString {
            append("{\"t\":").append(System.currentTimeMillis())
            append(",\"ev\":\"row\",\"q\":").appendJsonString(composing)
            // The active profile (CANTONESE, MANDARIN, …). Without it a 國 row and a 粵 row for the same
            // reading were indistinguishable, and Cantonese typed in 國 read as a 粵 ranking fault.
            if (profile.isNotEmpty()) append(",\"prof\":").appendJsonString(profile)
            append(",\"n\":").append(texts.size)
            append(",\"list\":[")
            shown.forEachIndexed { index, text ->
                if (index > 0) append(',')
                appendJsonString(text)
            }
            append("]}")
        })
    }

    /**
     * A candidate the user chose, with the state of the progressive-teaching chain at that moment.
     *
     * `partial` is the field that matters most: a full-commit pick consumes the entire composing text,
     * so a single character committed `partial=false` mid-phrase is silent data loss, and the teaching
     * chain never starts because it only begins on a partial pick.
     */
    fun candidatePick(
        text: String,
        partial: Boolean,
        inputCode: String,
        remaining: String,
        sessionExpected: String?,
        chainContinues: Boolean,
        profile: String = "",
    ) {
        if (!active) return
        emit(buildString {
            append("{\"t\":").append(System.currentTimeMillis())
            append(",\"ev\":\"pick\",\"txt\":").appendJsonString(text)
            if (profile.isNotEmpty()) append(",\"prof\":").appendJsonString(profile)
            append(",\"partial\":").append(partial)
            append(",\"code\":").appendJsonString(inputCode)
            append(",\"rest\":").appendJsonString(remaining)
            append(",\"expect\":").appendJsonString(sessionExpected.orEmpty())
            append(",\"chain\":").append(chainContinues)
            append('}')
        })
    }

    /**
     * What the field actually ended up containing, recorded when input on it finishes.
     *
     * Every other event is a step; this is the destination. Without it the offline pass can only infer
     * what the user was trying to produce, and inferring intent is precisely where a correction and a
     * workaround become indistinguishable. Capped at [MAX_RESULT_CHARS]: this is a label for the
     * session's taps, not a document archive, and it obeys the same password/incognito exclusions as
     * everything else here.
     */
    fun fieldResult(text: String, cursor: Int) {
        if (!active || text.isEmpty()) return
        val clipped = if (text.length > MAX_RESULT_CHARS) text.substring(0, MAX_RESULT_CHARS) else text
        emit(buildString {
            append("{\"t\":").append(System.currentTimeMillis())
            append(",\"ev\":\"result\",\"txt\":").appendJsonString(clipped)
            append(",\"cur\":").append(cursor)
            append(",\"clipped\":").append(clipped.length < text.length)
            append('}')
        })
    }

    /**
     * A spacebar press, with where it landed and the space key's bounds.
     *
     * Deliberately a separate event from [tap]: a space is not a letter, must never feed the correction
     * bookkeeping behind [PersonalTouchModel], and would distort every per-letter statistic if mixed in.
     * What matters is the vertical position — a press in the top band of the spacebar, just under the
     * bottom letter row, is a candidate for an `m`/`n`/`b` tap that fell short.
     */
    fun spaceTap(bx: Float, by: Float, keyLeft: Float, keyTop: Float, keyRight: Float, keyBottom: Float) {
        if (!active) return
        emit(buildString {
            append("{\"t\":").append(System.currentTimeMillis())
            append(",\"ev\":\"space\",\"bx\":").append(f(bx)).append(",\"by\":").append(f(by))
            append(",\"kl\":").append(f(keyLeft)).append(",\"kt\":").append(f(keyTop))
            append(",\"kr\":").append(f(keyRight)).append(",\"kb\":").append(f(keyBottom))
            append('}')
        })
    }

    /**
     * What the Enter key actually did, and whether text was composing at the time.
     *
     * Enter was the one input the log could not see: a newline reaches the editor as an ordinary text
     * commit and an editor action leaves no trace at all, so "Enter committed and broke the line in one
     * press" was a report that could not be checked against the record. [outcome] is one of
     * `commit-zhuyin`, `commit-raw`, `commit-composing`, `newline`, or `action:<NAME>`.
     */
    fun enter(outcome: String, composing: Boolean) {
        if (!active) return
        emit(buildString {
            append("{\"t\":").append(System.currentTimeMillis())
            append(",\"ev\":\"enter\",\"did\":").appendJsonString(outcome)
            append(",\"composing\":").append(composing).append('}')
        })
    }

    /** Text committed to the editor. [src] = char | word | suggestion | raw. */
    fun commit(text: String, src: String) {
        if (!mayLearn || text.isEmpty()) return
        if (src != "char") {
            lastTapEvidence = null
            pendingCorrection = null
        }
        if (!active) return
        emit(buildString {
            append("{\"t\":").append(System.currentTimeMillis())
            append(",\"ev\":\"commit\",\"src\":\"").append(src).append('"')
            append(",\"txt\":").appendJsonString(text).append('}')
        })
    }

    /**
     * A dictation that was typed into the field. Its text reaches the editor past [commit], so until v187 the log
     * showed words being corrected that nothing had typed. Same rules as everything else here: never in a password field.
     */
    fun dictation(text: String, seconds: Long, reworded: Boolean, prompted: Boolean) {
        lastTapEvidence = null
        pendingCorrection = null
        if (!active || text.isEmpty()) return
        val clipped = text.take(MAX_RESULT_CHARS)
        emit(buildString {
            append("{\"t\":").append(System.currentTimeMillis())
            append(",\"ev\":\"dictation\",\"txt\":").appendJsonString(clipped)
            append(",\"sec\":").append(seconds)
            append(",\"reworded\":").append(reworded)
            append(",\"prompted\":").append(prompted)
            append(",\"clipped\":").append(clipped.length < text.length)
            append('}')
        })
    }

    /**
     * A backspace / delete. [unit] = char | word, [text] the characters actually removed.
     *
     * Without the payload the edit timeline cannot be replayed: a delete is a hole, and the document
     * has to be guessed at from the commits around it. With it, every correction has a known before
     * and after, which is the difference between diagnosing a retype and theorising about one.
     */
    fun delete(unit: String, text: String = "") {
        if (!mayLearn) return
        if (unit == "char" && pendingCorrection == null) {
            val evidence = lastTapEvidence
            pendingCorrection = evidence?.takeIf {
                System.currentTimeMillis() - it.timestamp <= CORRECTION_WINDOW_MS
            }
        } else {
            // Multi-character/word deletion is editing, not a trustworthy single-key correction sample.
            pendingCorrection = null
        }
        lastTapEvidence = null
        if (!active) return
        emit(buildString {
            append("{\"t\":").append(System.currentTimeMillis())
            append(",\"ev\":\"del\",\"unit\":\"").append(unit).append('"')
            if (text.isNotEmpty()) append(",\"txt\":").appendJsonString(text)
            append('}')
        })
    }

    // --- internals ---------------------------------------------------------------------------------

    private fun emit(line: String) {
        io.execute {
            runCatching {
                val w = rollWriter() ?: return@execute
                if (bytesInDay >= MAX_FILE_BYTES) return@execute
                w.write(line)
                w.write("\n")
                w.flush()
                bytesInDay += line.length + 1
            }
        }
    }

    /** Returns the writer for today, rotating at midnight and pruning old files. Runs on the io thread only. */
    private fun rollWriter(): java.io.Writer? {
        val dir = baseDir ?: return null
        val day = dayStamp()
        if (day != currentDay || writer == null) {
            runCatching { writer?.close() }
            val f = File(dir, "events-$day.jsonl")
            bytesInDay = if (f.exists()) f.length() else 0L
            // Append mode so a mid-day service restart doesn't truncate today's log.
            writer = java.io.BufferedWriter(
                java.io.OutputStreamWriter(java.io.FileOutputStream(f, /* append = */ true), Charsets.UTF_8),
            )
            currentDay = day
            pruneOldFiles(dir)
            // Stamped on every writer open, so a build change mid-day is visible in the file rather
            // than having to be inferred from which fields happen to be present.
            writer?.let { w ->
                runCatching {
                    val meta = "{\"t\":${System.currentTimeMillis()},\"ev\":\"meta\",\"v\":$SCHEMA_VERSION" +
                        ",\"app\":\"${BuildConfig.VERSION_NAME}\",\"code\":${BuildConfig.VERSION_CODE}}"
                    w.write(meta)
                    w.write("\n")
                    w.flush()
                    bytesInDay += meta.length + 1
                }
            }
        }
        return writer
    }

    private fun pruneOldFiles(dir: File) {
        val files = dir.listFiles { f -> f.name.startsWith("events-") && f.name.endsWith(".jsonl") } ?: return
        if (files.size <= RETENTION_DAYS) return
        files.sortedByDescending { it.name }.drop(RETENTION_DAYS).forEach { runCatching { it.delete() } }
    }

    private fun dayStamp(): String {
        // yyyyMMdd in local time, without pulling in a formatter allocation per call.
        val cal = java.util.Calendar.getInstance()
        val y = cal.get(java.util.Calendar.YEAR)
        val m = cal.get(java.util.Calendar.MONTH) + 1
        val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
        return "%04d%02d%02d".format(y, m, d)
    }

    private fun f(v: Float): String = if (v.isFinite()) "%.1f".format(v) else "0"

    /** Score terms need real precision: FLIP_MARGIN is 0.15, so one decimal place erases the decision. */
    private fun g(v: Double): String = if (v.isFinite()) "%.3f".format(v) else "0"

    private fun StringBuilder.appendJsonString(s: String): StringBuilder {
        append('"')
        for (ch in s) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
        return this
    }

    /** Flush + close (called on service destroy). */
    fun shutdown() {
        io.execute { runCatching { writer?.flush(); writer?.close() }; writer = null }
        io.shutdown()
        runCatching { io.awaitTermination(1, TimeUnit.SECONDS) }
    }

    private const val CORRECTION_WINDOW_MS = 3_500L
    private const val MAX_RESULT_CHARS = 2_000
    private const val MAX_ROW_CANDIDATES = 8
}
