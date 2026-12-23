/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */

package dev.patrickgold.florisboard.dictate

import android.icu.text.Transliterator
import android.os.Build
import dev.patrickgold.florisboard.ime.core.ChineseQuotes

/**
 * Final, local script guard for Chinese dictation. It runs after ASR and every AI cleanup step, so a
 * provider cannot accidentally leave or reintroduce Simplified Chinese. Latin text and punctuation
 * pass through unchanged, preserving English code-switching.
 *
 * Android exposes its full ICU Simplified-Traditional transliterator from API 29. The fork still
 * supports API 26-28, where a deliberately conservative fallback converts only common unambiguous
 * characters; it never guesses context-sensitive pairs such as 发/發/髮 or 后/後/后.
 */
internal object TraditionalChineseNormalizer {
    /**
     * [cornerQuotes] also puts double-quoted Chinese into 「…」 ([ChineseQuotes.convertDictated]). It runs
     * on every live preview as well as the final text, so the preview shows what will be committed.
     */
    fun normalize(text: String, variant: TraditionalChineseVariant?, cornerQuotes: Boolean = false): String {
        if (text.isEmpty() || variant == null) return text
        val script = normalizeScript(text, variant)
        return if (cornerQuotes) ChineseQuotes.convertDictated(script) else script
    }

    private fun normalizeScript(text: String, variant: TraditionalChineseVariant): String {
        val traditional = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                Transliterator.getInstance("Simplified-Traditional").transliterate(text)
            }.getOrElse { SimplifiedTraditionalFallback.convert(text) }
        } else {
            SimplifiedTraditionalFallback.convert(text)
        }
        return when (variant) {
            // Genuine auto-detection may return English, Mandarin, Cantonese, or a mixture. ICU changes
            // only Simplified Han characters here, so English/code-switching passes through untouched.
            // The model prompt owns Taiwan/Hong Kong vocabulary; this branch guarantees script only.
            TraditionalChineseVariant.GENERIC -> traditional
            // Taiwan standard prefers 裡. Do not translate vocabulary here: the cleanup prompt owns word
            // choice, while this final guard owns script correctness only.
            TraditionalChineseVariant.TAIWAN -> traditional.replace('裏', '裡')
            TraditionalChineseVariant.HONG_KONG -> traditional
        }
    }
}

/** Conservative Android 8/9 fallback; current Galaxy devices use ICU's full table above. */
internal object SimplifiedTraditionalFallback {
    private val characters = mapOf(
        '业' to '業', '东' to '東', '两' to '兩', '严' to '嚴', '个' to '個',
        '丽' to '麗', '义' to '義', '乌' to '烏', '习' to '習', '书' to '書',
        '买' to '買', '乱' to '亂', '争' to '爭', '亚' to '亞', '亲' to '親',
        '亿' to '億', '从' to '從', '仪' to '儀', '们' to '們', '众' to '眾',
        '会' to '會', '传' to '傳', '伤' to '傷', '伦' to '倫', '伟' to '偉',
        '体' to '體', '侦' to '偵', '侧' to '側', '倾' to '傾', '储' to '儲',
        '儿' to '兒', '兰' to '蘭', '关' to '關', '兴' to '興', '养' to '養',
        '兽' to '獸', '写' to '寫', '军' to '軍', '农' to '農', '决' to '決',
        '冻' to '凍', '净' to '淨', '凤' to '鳳', '击' to '擊', '则' to '則',
        '刚' to '剛', '创' to '創', '别' to '別', '剧' to '劇', '劝' to '勸',
        '办' to '辦', '务' to '務', '动' to '動', '励' to '勵', '劳' to '勞',
        '华' to '華', '单' to '單', '卫' to '衛', '却' to '卻', '厅' to '廳',
        '压' to '壓', '县' to '縣', '双' to '雙', '变' to '變', '号' to '號',
        '听' to '聽', '员' to '員', '响' to '響', '团' to '團', '园' to '園',
        '围' to '圍', '国' to '國', '图' to '圖', '圆' to '圓', '场' to '場',
        '坚' to '堅', '声' to '聲', '处' to '處', '备' to '備', '头' to '頭',
        '夺' to '奪', '奋' to '奮', '奖' to '獎', '妇' to '婦', '孙' to '孫',
        '学' to '學', '宁' to '寧', '宝' to '寶', '实' to '實', '宠' to '寵',
        '审' to '審', '宪' to '憲', '宽' to '寬', '对' to '對', '导' to '導',
        '将' to '將', '尔' to '爾', '尘' to '塵', '尽' to '盡', '层' to '層',
        '属' to '屬', '岁' to '歲', '岛' to '島', '岭' to '嶺', '币' to '幣',
        '帅' to '帥', '师' to '師', '帐' to '帳', '带' to '帶', '帮' to '幫',
        '庆' to '慶', '库' to '庫', '应' to '應', '庙' to '廟', '废' to '廢',
        '广' to '廣', '开' to '開', '异' to '異', '张' to '張', '归' to '歸',
        '录' to '錄', '忆' to '憶', '忧' to '憂', '怀' to '懷', '态' to '態',
        '总' to '總', '恋' to '戀', '悦' to '悅', '悬' to '懸', '惊' to '驚',
        '惨' to '慘', '惯' to '慣', '懒' to '懶', '戏' to '戲', '战' to '戰',
        '户' to '戶', '护' to '護', '报' to '報', '拟' to '擬', '拥' to '擁',
        '择' to '擇', '挥' to '揮', '损' to '損', '授' to '授', '揽' to '攬',
        '摄' to '攝', '摆' to '擺', '敌' to '敵', '数' to '數', '斩' to '斬',
        '断' to '斷', '无' to '無', '旧' to '舊', '时' to '時', '显' to '顯',
        '暂' to '暫', '机' to '機', '杀' to '殺', '杂' to '雜', '权' to '權',
        '条' to '條', '来' to '來', '构' to '構', '枪' to '槍', '柜' to '櫃',
        '标' to '標', '树' to '樹', '样' to '樣', '档' to '檔', '桥' to '橋',
        '梦' to '夢', '检' to '檢', '楼' to '樓', '欢' to '歡', '欧' to '歐',
        '残' to '殘', '气' to '氣', '汉' to '漢', '没' to '沒', '洁' to '潔',
        '测' to '測', '济' to '濟', '浓' to '濃', '涛' to '濤', '涨' to '漲',
        '渐' to '漸', '湾' to '灣', '湿' to '濕', '满' to '滿', '滤' to '濾',
        '灭' to '滅', '灵' to '靈', '灾' to '災', '炉' to '爐', '烦' to '煩',
        '烧' to '燒', '热' to '熱', '爱' to '愛', '牵' to '牽', '状' to '狀',
        '独' to '獨', '狭' to '狹', '猎' to '獵', '猫' to '貓', '献' to '獻',
        '环' to '環', '现' to '現', '画' to '畫', '畅' to '暢', '疗' to '療',
        '疯' to '瘋', '监' to '監', '盖' to '蓋', '盘' to '盤', '矿' to '礦',
        '码' to '碼', '砖' to '磚', '确' to '確', '碍' to '礙', '礼' to '禮',
        '离' to '離', '积' to '積', '称' to '稱', '稳' to '穩', '穷' to '窮',
        '竞' to '競', '笔' to '筆', '笼' to '籠', '签' to '簽', '简' to '簡',
        '类' to '類', '粤' to '粵', '粮' to '糧', '紧' to '緊', '红' to '紅',
        '约' to '約', '级' to '級', '纪' to '紀', '线' to '線', '组' to '組',
        '细' to '細', '终' to '終', '经' to '經', '结' to '結', '给' to '給',
        '络' to '絡', '统' to '統', '绝' to '絕', '继' to '繼', '续' to '續',
        '维' to '維', '绿' to '綠', '网' to '網', '罗' to '羅', '罚' to '罰',
        '罢' to '罷', '职' to '職', '联' to '聯', '聪' to '聰', '肾' to '腎',
        '胆' to '膽', '胜' to '勝', '胶' to '膠', '脑' to '腦', '腻' to '膩',
        '腾' to '騰', '舰' to '艦', '艳' to '豔', '艺' to '藝', '药' to '藥',
        '获' to '獲', '营' to '營', '萧' to '蕭', '蓝' to '藍', '虑' to '慮',
        '虚' to '虛', '虫' to '蟲', '虽' to '雖', '蛮' to '蠻', '补' to '補',
        '衬' to '襯', '装' to '裝', '见' to '見', '观' to '觀', '规' to '規',
        '视' to '視', '览' to '覽', '觉' to '覺', '触' to '觸', '计' to '計',
        '订' to '訂', '认' to '認', '讨' to '討', '训' to '訓', '记' to '記',
        '讲' to '講', '许' to '許', '论' to '論', '设' to '設', '证' to '證',
        '评' to '評', '识' to '識', '诉' to '訴', '词' to '詞', '试' to '試',
        '话' to '話', '该' to '該', '详' to '詳', '语' to '語', '误' to '誤',
        '说' to '說', '请' to '請', '诸' to '諸', '读' to '讀', '谁' to '誰',
        '调' to '調', '谈' to '談', '谋' to '謀', '谢' to '謝', '贝' to '貝',
        '负' to '負', '财' to '財', '责' to '責', '败' to '敗', '货' to '貨',
        '质' to '質', '购' to '購', '贵' to '貴', '费' to '費', '资' to '資',
        '赵' to '趙', '车' to '車', '轨' to '軌', '转' to '轉', '轮' to '輪',
        '软' to '軟', '轻' to '輕', '载' to '載', '较' to '較', '辑' to '輯',
        '输' to '輸',
        '达' to '達', '迁' to '遷', '过' to '過', '运' to '運', '还' to '還',
        '这' to '這', '进' to '進', '连' to '連', '迟' to '遲', '选' to '選',
        '遗' to '遺', '邮' to '郵', '邻' to '鄰', '郑' to '鄭', '钢' to '鋼',
        '钱' to '錢', '铁' to '鐵', '银' to '銀', '销' to '銷', '锁' to '鎖',
        '错' to '錯', '键' to '鍵', '长' to '長', '门' to '門', '闪' to '閃',
        '闭' to '閉', '问' to '問', '间' to '間', '闻' to '聞', '队' to '隊',
        '阳' to '陽', '阴' to '陰', '阵' to '陣', '阶' to '階', '际' to '際',
        '陆' to '陸', '陈' to '陳', '险' to '險', '随' to '隨', '隐' to '隱',
        '难' to '難', '雾' to '霧', '静' to '靜', '页' to '頁', '顶' to '頂',
        '项' to '項', '顺' to '順', '须' to '須', '顾' to '顧', '领' to '領',
        '频' to '頻', '题' to '題', '额' to '額', '风' to '風', '飞' to '飛',
        '饭' to '飯', '饮' to '飲', '饰' to '飾', '饱' to '飽', '馆' to '館',
        '马' to '馬', '驱' to '驅', '验' to '驗', '鱼' to '魚', '鸟' to '鳥',
        '鸡' to '雞', '麦' to '麥', '黄' to '黃', '齐' to '齊',
    )

    fun convert(text: String): String = buildString(text.length) {
        text.forEach { append(characters[it] ?: it) }
    }
}
