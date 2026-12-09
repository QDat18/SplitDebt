package com.splitdebt.api.service.bot;

import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Trách nhiệm file: Tìm lệnh phù hợp cho một tin nhắn và tự sinh nội dung /help từ danh sách lệnh.
 */
@Component
public class BotCommandRegistry {

    private final List<BotCommand> commands;
    private final Map<String, BotCommand> bySlash = new HashMap<>();

    public BotCommandRegistry(List<BotCommand> commands) {
        List<BotCommand> sorted = new ArrayList<>(commands);
        sorted.sort(Comparator.comparingInt(BotCommand::order));
        this.commands = List.copyOf(sorted);
        for (BotCommand c : this.commands) {
            register(c.name(), c);
            for (String alias : c.aliases()) {
                register(alias, c);
            }
        }
    }

    private void register(String key, BotCommand c) {
        String k = key.toLowerCase(Locale.ROOT);
        BotCommand existing = bySlash.putIfAbsent(k, c);
        if (existing != null && existing != c) {
            throw new IllegalStateException("Trùng tên lệnh bot: " + key);
        }
    }

    public List<BotCommand> all() {
        return commands;
    }

    /** Một lệnh và phần tham số đi kèm. command = null nghĩa là cần hiện hướng dẫn. */
    public record Resolved(BotCommand command, String args) {}

    /**
     * "/chiquy 200k xăng" → lệnh /chiquy. So khớp đúng nguyên từ đầu tiên,
     * nên "/chiquy" không còn bị nhận nhầm thành "/chi" như bản cũ.
     */
    public Resolved resolveSlash(String text) {
        String trimmed = text.trim();
        String[] parts = trimmed.split("\\s+", 2);
        String key = parts[0].toLowerCase(Locale.ROOT);
        String args = parts.length > 1 ? parts[1].trim() : "";
        return new Resolved(bySlash.get(key), args);
    }

    /** "@bot xem số dư" → lệnh đầu tiên (theo order) nhận câu này. */
    public Resolved resolveNatural(String body, BotContext ctx) {
        String norm = BotText.normalize(body);
        if (norm.isEmpty()) return new Resolved(null, "");
        for (BotCommand c : commands) {
            if (c.matchesNatural(norm, ctx)) {
                return new Resolved(c, body);
            }
        }
        return new Resolved(null, body);
    }

    public BotCard helpCard() {
        List<String> lines = new ArrayList<>();
        for (BotCommand c : commands) {
            lines.add("• " + c.usage() + " — " + c.description());
        }
        lines.add("• /help — Xem hướng dẫn này");
        lines.add("Mẹo: có thể gõ tự nhiên, ví dụ \"@bot 1.5tr tiền phòng\" hoặc \"@bot xem số dư\".");
        lines.add("Lệnh ghi tiền (/chi, /gopquy, /chiquy) sẽ hỏi xác nhận trước khi lưu, và hoàn tác được bằng /huy trong 10 phút.");
        return BotCard.help("Trợ lý nhóm SplitDebt", lines);
    }

    public BotCard unsupportedNaturalCard() {
        return BotCard.help(
                "Mình là trợ lý tài chính nhóm SplitDebt",
                List.of(
                        "Mình không phải bot trò chuyện tự do, mà chuyên hỗ trợ chia tiền, xem số dư, quản lý quỹ và chốt nợ trong nhóm.",
                        "Thử gõ tự nhiên: \"@bot chia 240k lẩu @Hùng\" • \"@bot xem số dư\" • \"@bot xem quỹ\" • \"@bot chốt nợ\"",
                        "Hoặc gõ /help để xem toàn bộ danh sách lệnh."
                )
        );
    }
}
