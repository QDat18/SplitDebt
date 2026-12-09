package com.splitdebt.api.service.bot;

import java.util.ArrayList;
import java.util.List;

/**
 * Nội dung một thẻ bot. Được lưu vào GroupMessage.payload dưới dạng JSON
 * và đồng thời được chuyển thành chữ (content) để app cũ vẫn đọc được.
 *
 * @param kind    INFO (thông tin), CONFIRM (chờ xác nhận), RESULT (đã làm xong), ERROR (lỗi), HELP (hướng dẫn)
 * @param title   tiêu đề thẻ
 * @param lines   các dòng nội dung
 * @param actionId id của BotPendingAction nếu thẻ có nút bấm
 * @param options các lựa chọn nhanh (vd khi tag tên trùng: mỗi option là một lệnh gửi lại)
 */
public record BotCard(
        String kind,
        String title,
        List<String> lines,
        Long actionId,
        List<Option> options,
        boolean viaAi
) {

    public BotCard(String kind, String title, List<String> lines, Long actionId, List<Option> options) {
        this(kind, title, lines, actionId, options, false);
    }

    public static final String PREFIX = "🤖 [SplitDebt Bot] ";

    public record Option(String label, String command) {}

    public static BotCard info(String title, List<String> lines) {
        return new BotCard("INFO", title, lines, null, List.of(), false);
    }

    public static BotCard result(String title, List<String> lines) {
        return new BotCard("RESULT", title, lines, null, List.of(), false);
    }

    public static BotCard error(String title, List<String> lines) {
        return new BotCard("ERROR", title, lines, null, List.of(), false);
    }

    public static BotCard help(String title, List<String> lines) {
        return new BotCard("HELP", title, lines, null, List.of(), false);
    }

    public static BotCard choice(String title, List<String> lines, List<Option> options) {
        return new BotCard("CHOICE", title, lines, null, options, false);
    }

    public BotCard withAction(Long id) {
        return new BotCard("CONFIRM", title, lines, id, options, viaAi);
    }

    public BotCard withViaAi(boolean ai) {
        return new BotCard(kind, title, lines, actionId, options, ai);
    }

    /** Chữ hiển thị dự phòng, giữ đúng định dạng cũ "🤖 [SplitDebt Bot] ..." để app cũ vẫn nhận ra. */
    public String toText() {
        List<String> all = new ArrayList<>();
        all.add(PREFIX + title);
        for (String line : lines) {
            all.add(line);
        }
        for (Option o : options) {
            all.add("• " + o.label() + ": " + o.command());
        }
        return String.join("\n", all);
    }
}
