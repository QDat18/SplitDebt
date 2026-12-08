package com.splitdebt.api.service.bot;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class BotAmountParserTest {

    @ParameterizedTest
    @CsvSource({
            "'240k Lẩu thái', 240000, Lẩu thái",
            "'1.5tr Tiền phòng', 1500000, Tiền phòng",
            "'1,5tr Tiền phòng', 1500000, Tiền phòng",
            "'1tr5 Tiền phòng', 1500000, Tiền phòng",
            "'1tr05 Tiền phòng', 1050000, Tiền phòng",
            "'2 triệu tiền nhà', 2000000, tiền nhà",
            "'3 củ', 3000000, ''",
            "'50 ngàn cà phê', 50000, cà phê",
            "'240.000đ ăn trưa', 240000, ăn trưa",
            "'ăn trưa 50000', 50000, ăn trưa"
    })
    void parsesVietnameseAmounts(String input, long expected, String rest) {
        BotAmountParser.ParsedAmount p = BotAmountParser.parse(input);
        assertEquals(0, BigDecimal.valueOf(expected).compareTo(p.amount()), input);
        assertEquals(rest == null ? "" : rest, p.remainingText());
    }

    @Test
    void noAmount() {
        assertNull(BotAmountParser.parse("ăn lẩu tối nay").amount());
        assertNull(BotAmountParser.parse("").amount());
        // Số 3 chữ số không có đơn vị không bị hiểu là tiền
        assertNull(BotAmountParser.parse("phòng 205").amount());
    }
}
