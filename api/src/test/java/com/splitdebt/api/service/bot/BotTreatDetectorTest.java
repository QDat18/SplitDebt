package com.splitdebt.api.service.bot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/** Nhận ra câu "bao / khao / đãi cả nhóm" (người trả chịu hết, không ai nợ). */
class BotTreatDetectorTest {

    @ParameterizedTest(name = "[FIX-10] bao: {0}")
    @ValueSource(strings = {
            "ăn bún đậu 180k mình bao cả nhóm",
            "Ăn bún đậu mình bao cả nhóm",
            "tui khao 300k trà sữa",
            "hôm nay Lan đãi 500k",
            "mình mời cả nhóm ăn lẩu",
            "tui bao ca nhom 200k",
            "dai ca nhom 200k pizza"
    })
    @DisplayName("[FIX-10] Câu có nghĩa bao cả nhóm")
    void detectsTreat(String text) {
        assertTrue(BotTreatDetector.isTreat(text), text);
    }

    @ParameterizedTest(name = "[FIX-11] không phải bao: {0}")
    @ValueSource(strings = {
            "quỹ còn bao nhiêu",
            "bao giờ chốt sổ",
            "lẩu 240k chia đều cả nhóm",
            "chia đều mỗi người 50k",
            "thông báo họp 8h",
            "tiền phòng bao gồm điện nước 2tr",
            "moi nguoi 100k"
    })
    @DisplayName("[FIX-11] Câu chia tiền bình thường không bị hiểu là bao")
    void ignoresNormalSentences(String text) {
        assertFalse(BotTreatDetector.isTreat(text), text);
    }

    @ParameterizedTest(name = "[FIX-12] {0} → {1}")
    @CsvSource({
            "'Ăn bún đậu mình bao cả nhóm', 'Ăn bún đậu'",
            "'Trà sữa tui khao', 'Trà sữa'",
            "'Lẩu thái', 'Lẩu thái'"
    })
    @DisplayName("[FIX-12] Bỏ cụm 'mình bao cả nhóm' khỏi tên khoản chi")
    void stripsTreatPhraseFromTitle(String in, String out) {
        assertEquals(out, BotTreatDetector.stripTreatPhrase(in));
    }
}
