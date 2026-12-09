package com.splitdebt.api.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * Trách nhiệm file: Ngưỡng và công tắc của Trợ lý cảnh báo cho từng nhóm.
 * Tách riêng khỏi GroupSetting để không sửa bảng cài đặt nhóm sẵn có.
 * Ngân sách tháng vẫn đọc từ GroupSetting.monthlyBudgetLimit.
 */
@Entity
@Table(name = "group_alert_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GroupAlertSetting extends BaseEntity {

    public static final int DEFAULT_OVERDUE_DAYS = 7;
    public static final int DEFAULT_PENDING_CONFIRM_DAYS = 3;
    public static final BigDecimal DEFAULT_ANOMALY_MULTIPLIER = new BigDecimal("3.0");
    public static final BigDecimal DEFAULT_ANOMALY_MIN_AMOUNT = new BigDecimal("500000");
    public static final BigDecimal DEFAULT_FUND_LOW_THRESHOLD = new BigDecimal("100000");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false, unique = true)
    private Group group;

    @Builder.Default
    @Column(name = "alerts_enabled", nullable = false)
    private boolean alertsEnabled = true;

    @Builder.Default
    @Column(name = "overdue_enabled", nullable = false)
    private boolean overdueEnabled = true;

    @Builder.Default
    @Column(name = "pending_confirm_enabled", nullable = false)
    private boolean pendingConfirmEnabled = true;

    @Builder.Default
    @Column(name = "budget_enabled", nullable = false)
    private boolean budgetEnabled = true;

    @Builder.Default
    @Column(name = "anomaly_enabled", nullable = false)
    private boolean anomalyEnabled = true;

    @Builder.Default
    @Column(name = "fund_low_enabled", nullable = false)
    private boolean fundLowEnabled = true;

    @Builder.Default
    @Column(name = "weekly_summary_enabled", nullable = false)
    private boolean weeklySummaryEnabled = true;

    @Builder.Default
    @Column(name = "overdue_days", nullable = false)
    private int overdueDays = DEFAULT_OVERDUE_DAYS;

    @Builder.Default
    @Column(name = "pending_confirm_days", nullable = false)
    private int pendingConfirmDays = DEFAULT_PENDING_CONFIRM_DAYS;

    @Builder.Default
    @Column(name = "anomaly_multiplier", nullable = false, precision = 6, scale = 2)
    private BigDecimal anomalyMultiplier = DEFAULT_ANOMALY_MULTIPLIER;

    @Builder.Default
    @Column(name = "anomaly_min_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal anomalyMinAmount = DEFAULT_ANOMALY_MIN_AMOUNT;

    @Builder.Default
    @Column(name = "fund_low_threshold", nullable = false, precision = 19, scale = 2)
    private BigDecimal fundLowThreshold = DEFAULT_FUND_LOW_THRESHOLD;

    /** Cài đặt mặc định khi nhóm chưa từng chỉnh (không lưu xuống CSDL). */
    public static GroupAlertSetting defaults(Group group) {
        return GroupAlertSetting.builder().group(group).build();
    }
}
