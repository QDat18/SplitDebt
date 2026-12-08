package com.splitdebt.api.dto.chat;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;

public record MessageDto(
        Long id,
        Long groupId,
        Long senderId,
        String senderName,
        String content,
        LocalDateTime createdAt,
        String clientMessageId,
        /** TEXT hoặc BOT_CARD. */
        String type,
        /** Dữ liệu thẻ bot (null với tin nhắn chữ). */
        JsonNode payload,
        /** Trạng thái hành động gắn với thẻ (null nếu thẻ không có hành động). */
        BotActionDto action
) {
    /** Giữ constructor cũ cho tin nhắn chữ. */
    public MessageDto(Long id, Long groupId, Long senderId, String senderName,
                      String content, LocalDateTime createdAt, String clientMessageId) {
        this(id, groupId, senderId, senderName, content, createdAt, clientMessageId, "TEXT", null, null);
    }
}
