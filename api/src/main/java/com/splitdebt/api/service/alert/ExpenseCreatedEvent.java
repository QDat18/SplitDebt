package com.splitdebt.api.service.alert;

/**
 * Phát ra sau khi một khoản chi được lưu (ExpenseServiceImpl.createExpense).
 * GroupAlertService nghe sự kiện này SAU KHI transaction commit để kiểm tra luật R4
 * (khoản chi bất thường) ngay lập tức, không phải chờ tới lượt quét 20:00.
 */
public record ExpenseCreatedEvent(Long expenseId, Long groupId) {}
