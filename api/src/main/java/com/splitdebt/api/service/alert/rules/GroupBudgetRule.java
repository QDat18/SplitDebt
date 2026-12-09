package com.splitdebt.api.service.alert.rules;

import com.splitdebt.api.entity.Expense;
import com.splitdebt.api.entity.GroupAlertSetting;
import com.splitdebt.api.entity.GroupSetting;
import com.splitdebt.api.entity.enums.AlertType;
import com.splitdebt.api.repository.ExpenseRepository;
import com.splitdebt.api.repository.GroupAlertRepository;
import com.splitdebt.api.repository.GroupSettingRepository;
import com.splitdebt.api.service.alert.*;
import com.splitdebt.api.service.bot.BotText;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * R3 – Sắp vượt / đã vượt ngân sách tháng của nhóm.
 * Dùng lại GroupSetting.monthlyBudgetLimit (ô "ngân sách tháng" đã có trong Cài đặt nhóm).
 * Mức 1: đã chi ≥ 80%. Mức 2: đã chi ≥ 100%. Mỗi mức báo 1 lần trong tháng;
 * đã báo mức 2 thì không báo mức 1 nữa.
 */
@Component
@RequiredArgsConstructor
public class GroupBudgetRule implements AlertRule {

    static final BigDecimal LEVEL1 = BigDecimal.valueOf(80);
    static final BigDecimal LEVEL2 = BigDecimal.valueOf(100);

    private final GroupSettingRepository groupSettingRepository;
    private final ExpenseRepository expenseRepository;
    private final GroupAlertRepository groupAlertRepository;

    @Override
    public AlertType type() {
        return AlertType.BUDGET;
    }

    @Override
    public boolean enabledFor(GroupAlertSetting s) {
        return s.isBudgetEnabled();
    }

    @Override
    public List<AlertCandidate> evaluate(AlertContext ctx) {
        BigDecimal limit = groupSettingRepository.findByGroupId(ctx.groupId())
                .map(GroupSetting::getMonthlyBudgetLimit)
                .orElse(null);
        if (limit == null || limit.signum() <= 0) {
            return List.of();
        }
        YearMonth month = YearMonth.from(ctx.now());
        LocalDate from = month.atDay(1);
        LocalDate to = month.atEndOfMonth();
        BigDecimal spent = expenseRepository.findByGroupIdAndExpenseDateBetween(ctx.groupId(), from, to).stream()
                .map(Expense::getTotalAmount)
                .filter(a -> a != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal pct = spent.multiply(BigDecimal.valueOf(100)).divide(limit, 0, RoundingMode.DOWN);

        String keyBase = "BUDGET:g:" + ctx.groupId() + ":" + month;
        boolean level2 = pct.compareTo(LEVEL2) >= 0;
        boolean level1 = !level2 && pct.compareTo(LEVEL1) >= 0;
        if (!level1 && !level2) {
            return List.of();
        }
        if (level1 && groupAlertRepository.existsByDedupKey(keyBase + ":L2")) {
            return List.of();
        }

        long daysLeft = to.toEpochDay() - ctx.now().toLocalDate().toEpochDay();
        BigDecimal diff = limit.subtract(spent);
        String title = level2
                ? "Nhóm đã vượt ngân sách tháng " + month.getMonthValue()
                : "Nhóm đã dùng " + pct + "% ngân sách tháng " + month.getMonthValue();
        List<String> lines = List.of(
                "• Đã chi " + BotText.vnd(spent) + " / ngân sách " + BotText.vnd(limit) + " (" + pct + "%)",
                diff.signum() >= 0 ? "• Còn lại " + BotText.vnd(diff) : "• Vượt " + BotText.vnd(diff.abs()),
                "• Còn " + daysLeft + " ngày nữa là hết tháng"
        );
        return List.of(new AlertCandidate(
                type(),
                keyBase + (level2 ? ":L2" : ":L1"),
                List.of(),
                true,
                true,
                AlertCards.card(level2 ? AlertCards.DANGER : AlertCards.WARN, title, lines,
                        List.of(AlertCards.openGroup(ctx.groupId()))),
                title,
                "Đã chi " + BotText.vnd(spent) + " / " + BotText.vnd(limit) + " (" + pct + "%).",
                Map.of("groupId", String.valueOf(ctx.groupId()))
        ));
    }
}
