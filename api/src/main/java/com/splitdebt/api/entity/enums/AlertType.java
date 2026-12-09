package com.splitdebt.api.entity.enums;

/**
 * Các loại cảnh báo tự động (Trợ lý cảnh báo).
 * R1 OVERDUE_DEBT, R2 PENDING_CONFIRMATION, R3 BUDGET, R4 ANOMALOUS_EXPENSE, R5 FUND_LOW, R6 WEEKLY_SUMMARY.
 */
public enum AlertType {
    OVERDUE_DEBT,
    PENDING_CONFIRMATION,
    BUDGET,
    ANOMALOUS_EXPENSE,
    FUND_LOW,
    WEEKLY_SUMMARY;

    /** Loại thông báo đẩy tương ứng, vd GROUP_ALERT_OVERDUE_DEBT. */
    public String notificationType() {
        return "GROUP_ALERT_" + name();
    }

    /** R1, R2 là nhắc nợ cá nhân → dùng công tắc "nhắc nợ"; các loại còn lại dùng công tắc "cảnh báo nhóm". */
    public boolean isDebtReminder() {
        return this == OVERDUE_DEBT || this == PENDING_CONFIRMATION;
    }
}
