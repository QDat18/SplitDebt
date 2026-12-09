package com.splitdebt.api.service.alert;

import com.splitdebt.api.entity.enums.AlertType;
import com.splitdebt.api.service.bot.BotCard;

import java.util.List;
import java.util.Map;

/**
 * Một cảnh báo mà luật muốn gửi.
 *
 * @param type            loại cảnh báo
 * @param dedupKey        khóa chống lặp; cùng khóa thì chỉ gửi 1 lần
 * @param recipientIds    người nhận push. Rỗng + groupWide = mọi thành viên ACTIVE
 * @param groupWide       cảnh báo dành cho cả nhóm (hiện trong lịch sử của mọi người)
 * @param postToGroupChat có đăng thẻ vào chat nhóm không (R1, R2 gửi riêng nên = false)
 * @param card            nội dung thẻ (kind ALERT_INFO / ALERT_WARN / ALERT_DANGER)
 * @param pushTitle       tiêu đề thông báo đẩy
 * @param pushBody        nội dung thông báo đẩy
 * @param data            dữ liệu kèm push để app mở đúng màn hình (groupId, settlementId, expenseId…)
 */
public record AlertCandidate(
        AlertType type,
        String dedupKey,
        List<Long> recipientIds,
        boolean groupWide,
        boolean postToGroupChat,
        BotCard card,
        String pushTitle,
        String pushBody,
        Map<String, String> data
) {}
