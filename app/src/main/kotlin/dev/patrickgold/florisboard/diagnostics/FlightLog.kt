/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 */

package dev.patrickgold.florisboard.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import dev.patrickgold.florisboard.BuildConfig
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * The keyboard's flight recorder: what dictation and its animations did, so that something
 * that never stops can be explained afterwards instead of guessed at. It notes every change of the dictation
 * state with how long the last one took, and when one goes on for too long, or an animation keeps drawing while
 * dictation is idle, what the app was waiting for at that moment.
 *
 * It never holds what was typed or said: only states, times, setting names and error types. One file a day, next to
 * the typing log ([dev.patrickgold.florisboard.ime.text.keyboard.TypingTelemetry]) so a cable can fetch it, kept
 * for [KEEP_DAYS] days. Nothing uploads it. All work happens on a thread of its own.
 */
object FlightLog {
    private const val DIR = "diagnostics"
    private const val KEEP_DAYS = 14
    private const val MAX_FILE_BYTES = 2L * 1024 * 1024
    private const val MAX_EARLY = 50
    private const val LOOK_MS = 5_000L
    /** A look that comes this late means the phone had put the whole app to sleep. */
    private const val FROZEN_MS = 15_000L

    @Volatile var enabled = false
    /** What dictation is holding on to right now; asked only when something takes too long. */
    @Volatile var details: () -> String = { "" }

    private val io = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "flight-log").apply { isDaemon = true } }
    @Volatile private var dir: File? = null

    // Touched on the io thread only.
    /** Noted before [init]: the settings, for one, are opened before the log is. */
    private val early = ArrayDeque<String>()
    private val busy = RunawayWatch(45_000, 120_000, 300_000, 900_000, 3_600_000)
    private var looks: ScheduledFuture<*>? = null
    private var lastLookMs = 0L

    private val frames = FrameWatch(15_000, 60_000, 600_000, 3_600_000)

    fun init(context: Context) {
        if (dir != null) return
        val app = context.applicationContext
        // The external files folder needs no permission and is the one place a cable can read in a release build.
        val target = File(runCatching { app.getExternalFilesDir(null) }.getOrNull() ?: app.filesDir, DIR)
        open(target) { lastExit(app) }
    }

    internal fun open(target: File, lastExit: () -> String?) {
        submit {
            target.mkdirs()
            dir = target
            target.listFiles { f -> f.name.startsWith("flight-") }.orEmpty()
                .sortedByDescending { it.name }.drop(KEEP_DAYS).forEach { it.delete() }
            write("start", listOf("app" to BuildConfig.VERSION_NAME, "code" to BuildConfig.VERSION_CODE, "last" to lastExit()))
            while (early.isNotEmpty()) append(early.removeFirst())
        }
    }

    /** Why the app ended the last time: a crash, a freeze, an update, the system. */
    private fun lastExit(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        val exit = runCatching { manager.getHistoricalProcessExitReasons(null, 0, 1).firstOrNull() }.getOrNull() ?: return null
        return "reason=${exit.reason} status=${exit.status} at=${exit.timestamp} ${exit.description.orEmpty()}".trim()
    }

    fun note(event: String, vararg fields: Pair<String, Any?>) {
        val at = System.currentTimeMillis()
        submit { write(event, fields.asList(), at) }
    }

    /** An error by type and place. Its message is left out: a provider may repeat what was said in it. */
    fun problem(event: String, error: Throwable, vararg fields: Pair<String, Any?>) {
        val causes = generateSequence(error) { it.cause }.take(4).joinToString(" < ") { it.javaClass.name }
        val place = generateSequence(error) { it.cause }.take(4).last().stackTrace.take(6).joinToString(" | ")
        note(event, *fields, "error" to causes, "at" to place)
    }

    /** Dictation went [from] one state [to] another. [working] is true while something should come of it by itself. */
    fun dictation(from: String, to: String, working: Boolean) {
        val at = System.currentTimeMillis()
        val now = SystemClock.elapsedRealtime()
        submit {
            val took = busy.switchTo(if (working) to else null, now)
            write("state", listOf("from" to from, "to" to to, "tookMs" to took), at)
            if (working && looks == null) {
                lastLookMs = now
                looks = io.scheduleWithFixedDelay({ runCatching { look() } }, LOOK_MS, LOOK_MS, TimeUnit.MILLISECONDS)
            } else if (!working) {
                looks?.cancel(false)
                looks = null
            }
        }
    }

    private fun look() {
        val now = SystemClock.elapsedRealtime()
        val gap = now - lastLookMs
        lastLookMs = now
        if (gap > FROZEN_MS) write("asleep", listOf("forMs" to gap, "during" to busy.running))
        val age = busy.overdue(now) ?: return
        write("still-running", listOf("state" to busy.running, "forMs" to age) + surroundings())
    }

    /** One frame of a dictation animation. [wanted] is false when dictation is idle and it should have stopped. */
    fun frame(animation: String, wanted: Boolean) {
        val age = synchronized(frames) { frames.frame(animation, wanted, SystemClock.elapsedRealtime()) } ?: return
        val drawn = synchronized(frames) { frames.frames }
        submit { write("still-drawing", listOf("animation" to animation, "forMs" to age, "frames" to drawn) + surroundings()) }
    }

    /** What the app holds on to and which network calls are open, with the place each of them waits at. */
    private fun surroundings(): List<Pair<String, Any?>> {
        val runtime = Runtime.getRuntime()
        val waiting = Thread.getAllStackTraces().filterKeys { thread ->
            thread.name.contains("OkHttp") || thread.name == "main" || thread.name.startsWith("DefaultDispatcher")
        }.filterValues { stack -> stack.any { it.className.startsWith("dev.patrickgold") || it.className.startsWith("okhttp3") } }
            .entries.take(6).joinToString(" || ") { (thread, stack) ->
                // Thread names of OkHttp hold the address of the call: the kind is enough.
                "${thread.name.substringBefore(' ')} ${thread.state}: ${stack.take(8).joinToString(" | ")}"
            }
        return listOf(
            "details" to runCatching { details() }.getOrDefault("?"),
            "usedMb" to (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024),
            "waiting" to waiting,
        )
    }

    private fun submit(block: () -> Unit) {
        if (!enabled) return
        runCatching { io.execute { runCatching(block) } }
    }

    private fun write(event: String, fields: List<Pair<String, Any?>>, at: Long = System.currentTimeMillis()) {
        val line = flightLine(at, event, fields)
        if (dir != null) append(line) else if (early.size < MAX_EARLY) early.addLast(line)
    }

    private fun append(line: String) {
        val file = File(dir ?: return, "flight-${LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)}.jsonl")
        if (file.length() < MAX_FILE_BYTES) file.appendText(line + "\n")
    }
}

/** One line of the log. Fields without a value are left out. */
internal fun flightLine(at: Long, event: String, fields: List<Pair<String, Any?>>): String = buildString {
    append("{\"t\":").append(at).append(",\"ev\":").append(quoted(event))
    for ((name, value) in fields) {
        if (value == null) continue
        append(',').append(quoted(name)).append(':')
        if (value is Number || value is Boolean) append(value) else append(quoted(value.toString()))
    }
    append('}')
}

private fun quoted(text: String): String = buildString {
    append('"')
    for (c in text) when {
        c == '"' || c == '\\' -> append('\\').append(c)
        c < ' ' -> append(' ')
        else -> append(c)
    }
    append('"')
}
