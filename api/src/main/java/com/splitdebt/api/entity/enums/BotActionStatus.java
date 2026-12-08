package com.splitdebt.api.entity.enums;

/**
 * Vòng đời của một hành động bot:
 * PENDING → CONFIRMED (đã thực hiện) → UNDONE (đã hoàn tác)
 * PENDING → CANCELLED / EXPIRED / FAILED
 */
public enum BotActionStatus {
    PENDING,
    CONFIRMED,
    CANCELLED,
    EXPIRED,
    FAILED,
    UNDONE
}
