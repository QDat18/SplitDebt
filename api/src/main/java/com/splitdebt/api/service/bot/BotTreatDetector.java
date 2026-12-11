package com.splitdebt.api.service.bot;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Trách nhiệm file: Nhận ra câu "bao / khao / đãi / mời (cả nhóm)" — người trả chịu hết, không ai nợ.
 *
 * Dùng cho cả lệnh /chi gõ tay và câu @bot (lớp dự phòng khi AI không bật hoặc AI hiểu sai).
 * Tránh nhầm với: "bao nhiêu", "bao giờ", "bao lâu", "bao gồm", "thông báo", "mỗi người".
 */
public final class BotTreatDetector {

    private BotTreatDetector() {}

    /** Có dấu: "bao", "khao", "đãi", "mời" đứng thành từ riêng. */
    private static final Pattern TREAT_WORD = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(bao|khao|đãi|mời)(?![\\p{L}\\p{N}])");

    /** Không dấu, "dai"/"moi" dễ nhầm ("dài", "mỗi") nên phải đi kèm "cả nhóm"... */
    private static final Pattern TREAT_PLAIN = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(dai|moi)\\s+(ca|het|toan bo)\\s+(nhom|lu|phong|team|hoi)(?![\\p{L}\\p{N}])");

    /** "bao" không phải nghĩa đãi khách. */
    private static final Pattern NOT_TREAT_BAO = Pattern.compile(
            "(?<![\\p{L}\\p{N}])bao\\s+(nhiêu|nhieu|nhiu|giờ|gio|lâu|lau|gồm|gom|nhiêu|xa|cao|lớn|lon)(?![\\p{L}\\p{N}])");

    /** Cụm chỉ việc bao để bỏ khỏi tên khoản chi. */
    private static final Pattern TREAT_PHRASE = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(?:(?:tui|tôi|toi|mình|minh|em|anh|chị|chi|tao|để|de)\\s+)?"
                    + "(?:bao|khao|đãi|dai|mời|moi)"
                    + "(?:\\s+(?:cả|ca|hết|het|toàn bộ|toan bo)\\s+(?:nhóm|nhom|lũ|lu|phòng|phong|team|hội|hoi|anh em))?"
                    + "(?![\\p{L}\\p{N}])");

    public static boolean isTreat(String text) {
        if (text == null || text.isBlank()) return false;
        String lower = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        String withoutFalse = NOT_TREAT_BAO.matcher(lower).replaceAll(" ");
        if (TREAT_WORD.matcher(withoutFalse).find()) return true;
        return TREAT_PLAIN.matcher(fold(withoutFalse)).find();
    }

    /** Bỏ cụm "mình bao cả nhóm" khỏi tên khoản chi: "Ăn bún đậu mình bao cả nhóm" → "Ăn bún đậu". */
    public static String stripTreatPhrase(String title) {
        if (title == null) return "";
        return TREAT_PHRASE.matcher(Normalizer.normalize(title, Normalizer.Form.NFC))
                .replaceAll(" ").replaceAll("\\s+", " ").trim();
    }

    private static String fold(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.replace('đ', 'd').replace('Đ', 'D');
    }
}
