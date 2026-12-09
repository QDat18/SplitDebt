package com.splitdebt.api.service.alert;

import com.splitdebt.api.service.bot.BotCard;

import java.util.List;

/**
 * Tiện ích dựng thẻ cảnh báo.
 *
 * Thẻ dùng lại BotCard sẵn có: kind = ALERT_INFO (xanh, tổng kết), ALERT_WARN (vàng, nhắc),
 * ALERT_DANGER (đỏ, vượt ngân sách / bất thường). Các nút hành động là Option với command dạng
 * "app://<màn hình>?tham_số" để app mở đúng màn hình thay vì gửi lệnh chat.
 */
public final class AlertCards {

    public static final String INFO = "ALERT_INFO";
    public static final String WARN = "ALERT_WARN";
    public static final String DANGER = "ALERT_DANGER";

    private AlertCards() {}

    public static BotCard card(String kind, String title, List<String> lines, List<BotCard.Option> actions) {
        return new BotCard(kind, title, lines, null, actions);
    }

    public static BotCard.Option openSettlements(Long groupId) {
        return new BotCard.Option("Mở thanh toán / VietQR", "app://settlements?groupId=" + groupId);
    }

    public static BotCard.Option openExpense(Long groupId, Long expenseId) {
        return new BotCard.Option("Xem khoản chi", "app://expense?groupId=" + groupId + "&expenseId=" + expenseId);
    }

    public static BotCard.Option openFund(Long groupId) {
        return new BotCard.Option("Góp quỹ", "app://fund?groupId=" + groupId);
    }

    public static BotCard.Option openGroup(Long groupId) {
        return new BotCard.Option("Xem chi tiêu nhóm", "app://group?groupId=" + groupId);
    }
}
