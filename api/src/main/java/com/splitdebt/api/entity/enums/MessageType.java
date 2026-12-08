package com.splitdebt.api.entity.enums;

/**
 * Loại tin nhắn trong chat nhóm.
 * TEXT: tin nhắn chữ thông thường. BOT_CARD: thẻ của bot, kèm payload JSON và có thể có nút bấm.
 * Tin nhắn cũ trong DB có type = null, được hiểu là TEXT.
 */
public enum MessageType {
    TEXT,
    BOT_CARD
}
