package com.splitdebt.api.service.bot;

/**
 * Kết quả xử lý một lệnh.
 *
 * @param card        thẻ bot sẽ được gửi vào chat
 * @param pushToGroup có gửi push cho cả nhóm không (chỉ true với việc làm thay đổi dữ liệu / thông báo quan trọng)
 */
public record BotReply(BotCard card, boolean pushToGroup) {

    /** Câu trả lời tra cứu, không push. */
    public static BotReply quiet(BotCard card) {
        return new BotReply(card, false);
    }

    /** Đã làm thay đổi dữ liệu nhóm, push cho mọi người biết. */
    public static BotReply announce(BotCard card) {
        return new BotReply(card, true);
    }
}
