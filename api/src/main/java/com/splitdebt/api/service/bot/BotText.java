package com.splitdebt.api.service.bot;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.util.Locale;

/** Tiện ích chữ dùng chung cho bot: bỏ dấu tiếng Việt, định dạng tiền. */
public final class BotText {

    private BotText() {}

    /** "Hùng Đỗ" → "hung do". */
    public static String normalize(String raw) {
        if (raw == null) return "";
        String decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD);
        String stripped = decomposed.replaceAll("\\p{M}+", "");
        return stripped.replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT).trim();
    }

    /** Chữ thường nhưng giữ dấu (dạng NFC), để phân biệt Hùng và Hưng. */
    public static String lowerKeepAccents(String raw) {
        if (raw == null) return "";
        return Normalizer.normalize(raw, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).trim();
    }

    public static String vnd(BigDecimal amount) {
        if (amount == null) return "0 đ";
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.US);
        nf.setMaximumFractionDigits(0);
        return nf.format(amount.setScale(0, RoundingMode.HALF_UP)) + " đ";
    }
}
