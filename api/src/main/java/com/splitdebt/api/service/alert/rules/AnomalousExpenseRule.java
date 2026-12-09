package com.splitdebt.api.service.alert.rules;

import com.splitdebt.api.entity.Expense;
import com.splitdebt.api.entity.GroupAlertSetting;
import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.enums.AlertType;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.repository.ExpenseRepository;
import com.splitdebt.api.service.alert.*;
import com.splitdebt.api.service.bot.BotText;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * R4 – Khoản chi bất thường.
 * Khoản chi lớn hơn anomalyMultiplier lần mức trung bình 30 ngày của nhóm VÀ ≥ anomalyMinAmount,
 * với điều kiện nhóm đã có ít nhất MIN_HISTORY khoản chi trong 30 ngày đó (tránh báo nhầm khi nhóm mới).
 *
 * Được gọi theo 2 đường:
 *  - ngay sau khi tạo khoản chi (ExpenseCreatedEvent → check(...))
 *  - trong lượt quét hằng ngày, cho các khoản chi tạo trong 24 giờ qua (phòng khi sự kiện bị lỡ)
 * Cả hai dùng cùng khóa chống lặp "ANOMALY:e:{id}" nên không bao giờ báo 2 lần.
 */
@Component
@RequiredArgsConstructor
public class AnomalousExpenseRule implements AlertRule {

    static final int MIN_HISTORY = 5;
    static final int WINDOW_DAYS = 30;

    private final ExpenseRepository expenseRepository;

    @Override
    public AlertType type() {
        return AlertType.ANOMALOUS_EXPENSE;
    }

    @Override
    public boolean enabledFor(GroupAlertSetting s) {
        return s.isAnomalyEnabled();
    }

    @Override
    public List<AlertCandidate> evaluate(AlertContext ctx) {
        LocalDate today = ctx.now().toLocalDate();
        List<Expense> window = expenseRepository.findByGroupIdAndExpenseDateBetween(
                ctx.groupId(), today.minusDays(WINDOW_DAYS + 1L), today.plusDays(1));
        List<AlertCandidate> out = new ArrayList<>();
        for (Expense e : window) {
            if (e.getCreatedAt() != null && !e.getCreatedAt().isBefore(ctx.now().minusHours(24))) {
                check(ctx, e, window).ifPresent(out::add);
            }
        }
        return out;
    }

    /** Kiểm tra một khoản chi cụ thể (dùng ngay sau khi khoản chi được tạo). */
    public Optional<AlertCandidate> checkExpense(AlertContext ctx, Expense expense) {
        LocalDate d = expense.getExpenseDate() != null ? expense.getExpenseDate() : ctx.now().toLocalDate();
        List<Expense> window = expenseRepository.findByGroupIdAndExpenseDateBetween(
                ctx.groupId(), d.minusDays(WINDOW_DAYS), d);
        return check(ctx, expense, window);
    }

    private Optional<AlertCandidate> check(AlertContext ctx, Expense e, List<Expense> window) {
        BigDecimal amount = e.getTotalAmount();
        if (amount == null || amount.compareTo(ctx.setting().getAnomalyMinAmount()) < 0) {
            return Optional.empty();
        }
        LocalDate d = e.getExpenseDate() != null ? e.getExpenseDate() : ctx.now().toLocalDate();
        LocalDate from = d.minusDays(WINDOW_DAYS);
        List<BigDecimal> history = window.stream()
                .filter(x -> !Objects.equals(x.getId(), e.getId()))
                .filter(x -> x.getExpenseDate() != null
                        && !x.getExpenseDate().isBefore(from) && !x.getExpenseDate().isAfter(d))
                .map(Expense::getTotalAmount)
                .filter(Objects::nonNull)
                .toList();
        if (history.size() < MIN_HISTORY) {
            return Optional.empty();
        }
        BigDecimal avg = history.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(history.size()), 0, RoundingMode.HALF_UP);
        if (avg.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal threshold = avg.multiply(ctx.setting().getAnomalyMultiplier());
        if (amount.compareTo(threshold) <= 0) {
            return Optional.empty();
        }

        BigDecimal ratio = amount.divide(avg, 1, RoundingMode.HALF_UP);
        String payer = e.getPayer() != null ? e.getPayer().getFullName() : "Một thành viên";
        LinkedHashSet<Long> recipients = new LinkedHashSet<>();
        if (e.getPayer() != null && ctx.isActiveMember(e.getPayer().getId())) {
            recipients.add(e.getPayer().getId());
        }
        for (GroupMember m : ctx.activeMembers()) {
            if (m.getRole() == GroupRole.OWNER && m.getUser() != null) {
                recipients.add(m.getUser().getId());
            }
        }
        String title = "Khoản chi lớn hơn thường lệ";
        return Optional.of(new AlertCandidate(
                type(),
                "ANOMALY:e:" + e.getId(),
                new ArrayList<>(recipients),
                true,
                true,
                AlertCards.card(AlertCards.DANGER, title, List.of(
                        "• \"" + e.getTitle() + "\" " + BotText.vnd(amount) + " do " + payer + " trả",
                        "• Gấp " + ratio.stripTrailingZeros().toPlainString()
                                + " lần mức trung bình 30 ngày (" + BotText.vnd(avg) + ")",
                        "Bạn kiểm tra giúp xem có nhập đúng số không nhé."
                ), List.of(AlertCards.openExpense(ctx.groupId(), e.getId()))),
                title + " · " + ctx.group().getName(),
                "\"" + e.getTitle() + "\" " + BotText.vnd(amount) + " gấp " + ratio.stripTrailingZeros().toPlainString()
                        + " lần mức trung bình. Kiểm tra giúp nhé.",
                Map.of("groupId", String.valueOf(ctx.groupId()), "expenseId", String.valueOf(e.getId()))
        ));
    }
}
