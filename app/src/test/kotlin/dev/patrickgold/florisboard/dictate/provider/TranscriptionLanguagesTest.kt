/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 */

package dev.patrickgold.florisboard.dictate.provider

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.io.path.createTempFile

private fun InputStream.line(): String = buildString {
    while (true) {
        val c = read()
        if (c < 0 || c == '\n'.code) break
        if (c != '\r'.code) append(c.toChar())
    }
}

/** Sends [requests] to a server on this machine that answers with [codes] in turn; returns the bodies it was sent. */
private suspend fun sent(vararg codes: Int, requests: suspend (OpenAiCompatibleClient, File) -> Unit): List<String> {
    val bodies = CopyOnWriteArrayList<String>()
    val audio = createTempFile(suffix = ".wav").toFile().apply { writeText("RIFF-test-audio") }
    ServerSocket(0, 0, InetAddress.getLoopbackAddress()).use { server ->
        thread(isDaemon = true) {
            for (code in codes) runCatching {
                server.accept().use { socket ->
                    val input = socket.getInputStream().buffered()
                    val head = generateSequence { input.line() }.takeWhile { it.isNotEmpty() }.toList()
                    head.first() shouldContain "POST /v1/audio/transcriptions"
                    val length = head.first { it.startsWith("Content-Length:", ignoreCase = true) }.substringAfter(':').trim().toInt()
                    bodies += input.readNBytes(length).decodeToString()
                    val answer = if (code == 200) """{"text":"ok"}""" else """{"error":{"message":"no such language"}}"""
                    socket.getOutputStream().write(
                        ("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${answer.length}\r\n" +
                            "Connection: close\r\n\r\n$answer").toByteArray(),
                    )
                }
            }
        }
        val url = "http://127.0.0.1:${server.localPort}/v1/"
        requests(OpenAiCompatibleClient(ProviderConfig(baseUrl = url, apiKey = "test")), audio)
    }
    audio.delete()
    return bodies
}

private fun String.fields(name: String): List<String> =
    Regex("name=\"${Regex.escape(name)}\"\r\n(?:Content-[^\r]*\r\n)*\r\n([^\r]*)\r\n").findAll(this).map { it.groupValues[1] }.toList()

class TranscriptionLanguagesTest : FunSpec({
    val seven = listOf("zh-TW", "yue-HK", "en", "fr", "ja", "de", "es")

    test("gpt-transcribe is told all seven languages, spelled its way, and never `language` as well") {
        val body = sent(200) { client, audio ->
            client.transcribe(TranscriptionRequest(audio, "gpt-transcribe", expectedLanguages = seven, prompt = "Hello."))
        }.single()
        body.fields("languages[]") shouldBe listOf("zh-tw", "yue", "en", "fr", "ja", "de", "es")
        body.fields("language") shouldBe emptyList()
        body.fields("model") shouldBe listOf("gpt-transcribe")
        body.fields("prompt") shouldBe listOf("Hello.")
    }

    test("a chosen language stays the only one, and without any the model detects freely") {
        val bodies = sent(200, 200) { client, audio ->
            client.transcribe(TranscriptionRequest(audio, "gpt-transcribe", language = "yue-HK", expectedLanguages = seven))
            client.transcribe(TranscriptionRequest(audio, "gpt-transcribe", language = "detect"))
        }
        bodies[0].fields("languages[]") shouldBe listOf("yue")
        bodies[0].fields("language") shouldBe emptyList()
        bodies[1] shouldNotContain "name=\"language"
    }

    test("models that take one language are asked exactly as before") {
        val bodies = sent(200, 200) { client, audio ->
            client.transcribe(TranscriptionRequest(audio, "whisper-large-v3", language = "zh-TW", expectedLanguages = seven))
            client.transcribe(TranscriptionRequest(audio, "openai/gpt-transcribe", expectedLanguages = seven))
        }
        bodies[0].fields("language") shouldBe listOf("zh")
        bodies[0].fields("languages[]") shouldBe emptyList()
        bodies[1] shouldNotContain "name=\"language"
    }

    test("a list the server refuses does not cost the dictation: it is asked again without") {
        val bodies = sent(400, 200) { client, audio ->
            client.transcribe(TranscriptionRequest(audio, "gpt-transcribe", expectedLanguages = seven)).text shouldBe "ok"
        }
        bodies.size shouldBe 2
        bodies[0].fields("languages[]").size shouldBe 7
        bodies[1] shouldNotContain "name=\"language"
    }
})
