package com.splitdebt.api.service.bot;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Đọc số tiền viết kiểu Việt Nam trong câu lệnh:
 * 240k, 1.5tr, 1tr5, 2 triệu, 3 củ, 50 ngàn, 240.000đ, 50000.
 * Trả về số tiền và phần chữ còn lại (đã bỏ số tiền).
 */
public final class BotAmountParser {

    private static final Pattern SHORTHAND_TR_PATTERN =
            Pattern.compile("(?i)(?:^|\\s)(\\d+)(?:tr|m)(\\d{1,3})(?=\\s|$)");
    private static final Pattern UNIT_AMOUNT_PATTERN =
            Pattern.compile("(?i)(?:^|\\s)(\\d+(?:[.,]\\d+)?)\\s*(tr|triệu|trieu|m|cu|củ|k|ngàn|ngan|nghìn|nghin)(?=\\s|$)");
    private static final Pattern PLAIN_AMOUNT_PATTERN =
            Pattern.compile("(?i)(?:^|\\s)(\\d{1,3}(?:[.,]\\d{3})+|\\d{4,})\\s*(?:đ|d|vnd)?(?=\\s|$)");

    /** Giới hạn trên để tránh gõ nhầm số quá lớn (1 tỷ đồng). */
    public static final BigDecimal MAX_AMOUNT = BigDecimal.valueOf(1_000_000_000L);

    private BotAmountParser() {}

    public record ParsedAmount(BigDecimal amount, String remainingText) {}

    public static ParsedAmount parse(String input) {
        if (input == null || input.isBlank()) {
            return new ParsedAmount(null, "");
        }
        Matcher trShort = SHORTHAND_TR_PATTERN.matcher(input);
        if (trShort.find()) {
            long millions = Long.parseLong(trShort.group(1));
            String frac = trShort.group(2);
            // "1tr5" = 1.5 triệu, "1tr05" = 1.05 triệu
            BigDecimal fraction = new BigDecimal("0." + frac);
            BigDecimal total = BigDecimal.valueOf(millions).add(fraction).multiply(BigDecimal.valueOf(1_000_000L));
            return new ParsedAmount(total.setScale(0, java.math.RoundingMode.HALF_UP), cut(input, trShort));
        }

        Matcher unitMatcher = UNIT_AMOUNT_PATTERN.matcher(input);
        if (unitMatcher.find()) {
            BigDecimal num = new BigDecimal(unitMatcher.group(1).replace(',', '.'));
            String unit = unitMatcher.group(2).toLowerCase(Locale.ROOT);
            long mult = (unit.startsWith("tr") || unit.equals("m") || unit.startsWith("cu") || unit.startsWith("củ"))
                    ? 1_000_000L
                    : 1_000L;
            BigDecimal total = num.multiply(BigDecimal.valueOf(mult)).setScale(0, java.math.RoundingMode.HALF_UP);
            return new ParsedAmount(total, cut(input, unitMatcher));
        }

        Matcher plainMatcher = PLAIN_AMOUNT_PATTERN.matcher(input);
        if (plainMatcher.find()) {
            String digits = plainMatcher.group(1).replace(".", "").replace(",", "");
            return new ParsedAmount(new BigDecimal(digits), cut(input, plainMatcher));
        }

        return new ParsedAmount(null, input.trim());
    }

    private static String cut(String input, Matcher m) {
        return (input.substring(0, m.start()) + " " + input.substring(m.end())).replaceAll("\\s+", " ").trim();
    }
}
