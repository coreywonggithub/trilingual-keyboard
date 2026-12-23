package dev.patrickgold.florisboard.ime.nlp.pinyin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import java.io.StringReader

class ZhuyinCodecTest : FunSpec({
    val codec = ZhuyinCodec.parse(
        StringReader(
            """
            ㄓㄨㄥ|zhong
            ㄨㄣ|wen
            ㄋㄧ|ni
            ㄏㄠ|hao
            ㄨㄥ|weng wong
            """.trimIndent().replace('|', '\t'),
        ),
    )

    test("decodes a multi-syllable phrase with explicit tones") {
        val result = codec.decode("ㄓㄨㄥˉㄨㄣˊ").first()
        result.pinyin shouldBe "zhongwen"
        result.remainingAfterPinyinPrefix("zhong") shouldBe "ㄨㄣˊ"
    }

    test("segments adjacent unmarked syllables") {
        codec.decode("ㄋㄧㄏㄠ").map { it.pinyin } shouldContain "nihao"
    }

    test("keeps ambiguous standard readings") {
        codec.decode("ㄨㄥ").map { it.pinyin } shouldBe listOf("weng", "wong")
    }

    test("rejects invalid composition and partial-prefix splits") {
        codec.decode("abc") shouldBe emptyList()
        codec.decode("ㄓㄨㄥㄨㄣ").first().remainingAfterPinyinPrefix("zhongw") shouldBe null
    }

    test("repairs a single invalid Daqian symbol without changing valid input") {
        codec.decodeWithTypoCorrection("ㄓㄨㄙ").map { it.pinyin } shouldContain "zhong"
        codec.decodeWithTypoCorrection("ㄋㄧ").map { it.pinyin } shouldBe listOf("ni")
    }

    test("predicts only symbols that can continue the current Daqian syllable") {
        val weights = codec.nextSymbolWeights("ㄓㄨ")
        weights.keys.map(Int::toChar).toSet() shouldBe setOf('ㄥ')
        weights.values.sum() shouldBe 1.0
    }

    test("exposes standard Daqian physical-key hints") {
        ZhuyinCodec.daqianHintFor('ㄅ'.code) shouldBe "1"
        ZhuyinCodec.daqianHintFor('ㄤ'.code) shouldBe ";"
        ZhuyinCodec.daqianHintFor('ㄦ'.code) shouldBe "-"
    }
})
