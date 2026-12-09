package com.splitdebt.api.dto.alert;

import com.splitdebt.api.entity.GroupAlertSetting;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Trách nhiệm file: Dữ liệu cấu hình "Trợ lý cảnh báo tự động" của một nhóm (GET/PUT /api/groups/{id}/alert-settings).
 * Trường null trong PUT = giữ nguyên. Giới hạn giá trị được kiểm tra ở GroupAlertSettingService. budgetLimit chỉ đọc, lấy từ hạn mức tháng trong Cài đặt nhóm.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupAlertSettingDto {
    private Boolean alertsEnabled;
    private Boolean overdueEnabled;
    private Boolean pendingConfirmEnabled;
    private Boolean budgetEnabled;
    private Boolean anomalyEnabled;
    private Boolean fundLowEnabled;
    private Boolean weeklySummaryEnabled;

    private Integer overdueDays;

    private Integer pendingConfirmDays;

    private BigDecimal anomalyMultiplier;

    private BigDecimal anomalyMinAmount;

    private BigDecimal fundLowThreshold;

    /** Chỉ đọc: hạn mức chi tháng (GroupSetting.monthlyBudgetLimit), null = chưa đặt. */
    private BigDecimal monthlyBudgetLimit;

    /** Chỉ đọc: người gọi có quyền sửa không (OWNER/ADMIN). */
    private Boolean canEdit;

    public static GroupAlertSettingDto from(GroupAlertSetting s, BigDecimal budget, boolean canEdit) {
        return GroupAlertSettingDto.builder()
                .alertsEnabled(s.isAlertsEnabled())
                .overdueEnabled(s.isOverdueEnabled())
                .pendingConfirmEnabled(s.isPendingConfirmEnabled())
                .budgetEnabled(s.isBudgetEnabled())
                .anomalyEnabled(s.isAnomalyEnabled())
                .fundLowEnabled(s.isFundLowEnabled())
                .weeklySummaryEnabled(s.isWeeklySummaryEnabled())
                .overdueDays(s.getOverdueDays())
                .pendingConfirmDays(s.getPendingConfirmDays())
                .anomalyMultiplier(s.getAnomalyMultiplier())
                .anomalyMinAmount(s.getAnomalyMinAmount())
                .fundLowThreshold(s.getFundLowThreshold())
                .monthlyBudgetLimit(budget)
                .canEdit(canEdit)
                .build();
    }
}
