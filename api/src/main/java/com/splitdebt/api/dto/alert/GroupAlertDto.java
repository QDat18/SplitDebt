package com.splitdebt.api.dto.alert;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;

/**
 * Trách nhiệm file: Một dòng trong "Lịch sử cảnh báo" của nhóm.
 *
 * @param card nội dung thẻ (kind, title, lines, options) để app vẽ lại giống thẻ trong chat
 */
public record GroupAlertDto(
        Long id,
        String type,
        String title,
        boolean groupWide,
        Long messageId,
        JsonNode card,
        LocalDateTime createdAt
) {}
