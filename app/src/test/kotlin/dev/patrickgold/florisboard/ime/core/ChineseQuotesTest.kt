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

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withData
import io.kotest.matchers.shouldBe

class ChineseQuotesTest : FunSpec({
    context("a typed straight quote opens, then closes, by the nearest corner bracket") {
        withData(
            nameFn = { "'${it.first}' -> ${it.second}" },
            "" to '「',
            "佢話" to '「',
            "佢話「" to '」',
            "佢話「收到" to '」',
            "佢話「收到」" to '「',
            "佢話「收到」，然後「" to '」',
            "「一」「二」" to '「',
            "hello \"world\" 你好" to '「',
        ) { (before, expected) ->
            ChineseQuotes.forTypedQuote('"', before) shouldBe expected
        }
    }

    test("curly and full-width quotes keep the side they name or follow the pairing") {
        ChineseQuotes.forTypedQuote('“', "佢話「") shouldBe '「'
        ChineseQuotes.forTypedQuote('”', "") shouldBe '」'
        ChineseQuotes.forTypedQuote('＂', "佢話「收到") shouldBe '」'
    }

    test("quote keys read what they type; no other key changes") {
        ChineseQuotes.keyLabel('"'.code) shouldBe "「」"
        ChineseQuotes.keyLabel('＂'.code) shouldBe "「」"
        ChineseQuotes.keyLabel('“'.code) shouldBe "「"
        ChineseQuotes.keyLabel('”'.code) shouldBe "」"
        listOf('\'', '‘', '’', '„', '«', '»', 'a', ',', '。').forEach {
            ChineseQuotes.keyLabel(it.code) shouldBe null
        }
    }

    test("only double quotes are recognised; the Pinyin apostrophe is not") {
        listOf("\"", "“", "”", "＂").forEach { ChineseQuotes.isDoubleQuote(it) shouldBe true }
        listOf("'", "‘", "「", "a", "\"\"").forEach { ChineseQuotes.isDoubleQuote(it) shouldBe false }
    }

    context("dictated Chinese goes into corner brackets") {
        withData(
            nameFn = { it.first },
            "他說\"你好\"然後走了" to "他說「你好」然後走了",
            "他說“你好”然後走了" to "他說「你好」然後走了",
            "佢話 \"收到\" 咁樣" to "佢話「收到」咁樣",
            "佢話\" 收到 \"。" to "佢話「收到」。",
            "叫佢\"OK\"就得" to "叫佢「OK」就得",
            "「一」 \"二\"" to "「一」「二」",
            "\"一\" \"二\"" to "「一」「二」",
            "佢話\"等陣" to "佢話「等陣",
            "𨋢\"壞咗\"" to "𨋢「壞咗」",
        ) { (spoken, expected) ->
            ChineseQuotes.convertDictated(spoken) shouldBe expected
        }
    }

    context("English and mixed dictation keep their quotes where no Chinese is involved") {
        withData(
            nameFn = { "'$it'" },
            "He said \"hello\" and left",
            "He said “hello” and left",
            "你好. He said \"hello\" and left",
            "no quotes 冇引號",
            "",
        ) { spoken ->
            ChineseQuotes.convertDictated(spoken) shouldBe spoken
        }
    }

    test("a space before English after a closing bracket stays") {
        ChineseQuotes.convertDictated("佢話\"收到\" and left") shouldBe "佢話「收到」 and left"
    }

    test("a live preview converts the same way as each word arrives") {
        ChineseQuotes.convertDictated("佢話\"") shouldBe "佢話「"
        ChineseQuotes.convertDictated("佢話\"收到") shouldBe "佢話「收到"
        ChineseQuotes.convertDictated("佢話\"收到\"") shouldBe "佢話「收到」"
    }
})
