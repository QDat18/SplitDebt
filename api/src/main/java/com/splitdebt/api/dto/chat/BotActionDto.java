package com.splitdebt.api.dto.chat;

import java.time.LocalDateTime;

/**
 * Trạng thái hành động gắn với một thẻ bot, để app biết nên hiện nút nào
 * (Xác nhận/Hủy khi PENDING, Hoàn tác khi CONFIRMED và còn trong hạn).
 */
public record BotActionDto(
        Long id,
        String actionType,
        String status,
        Long requesterId,
        LocalDateTime expiresAt,
        LocalDateTime undoableUntil,
        String errorMessage
) {}
