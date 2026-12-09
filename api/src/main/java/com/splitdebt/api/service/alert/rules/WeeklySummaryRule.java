package com.splitdebt.api.service.alert.rules;

import com.splitdebt.api.dto.settlement.NetBalanceDto;
import com.splitdebt.api.dto.settlement.SmartSettlementDto;
import com.splitdebt.api.entity.Expense;
import com.splitdebt.api.entity.GroupAlertSetting;
import com.splitdebt.api.entity.enums.AlertType;
import com.splitdebt.api.repository.ExpenseRepository;
import com.splitdebt.api.service.DebtCalculationService;
import com.splitdebt.api.service.SmartSettlementService;
import com.splitdebt.api.service.alert.*;
import com.splitdebt.api.service.bot.BotCard;
import com.splitdebt.api.service.bot.BotText;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * R6 – Tổng kết tuần.
 * Gửi vào chat nhóm sau 20:00 Chủ nhật (hoặc trong ngày thứ Hai, phòng khi server ngủ tối Chủ nhật),
 * chỉ khi tuần đó có ít nhất 1 khoản chi. Tuần = thứ Hai → Chủ nhật. Mỗi tuần gửi 1 lần.
 * Các con số do backend tính; LLM (nếu bật) chỉ viết dòng nhận xét cuối.
 */
@Component
@RequiredArgsConstructor
public class WeeklySummaryRule implements AlertRule {

    static final LocalTime SEND_AFTER = LocalTime.of(20, 0);
    private static final DateTimeFormatter DM = DateTimeFormatter.ofPattern("dd/MM");

    private final ExpenseRepository expenseRepository;
    private final DebtCalculationService debtCalculationService;
    private final SmartSettlementService smartSettlementService;
    private final WeeklyCommentWriter commentWriter;

    @Override
    public AlertType type() {
        return AlertType.WEEKLY_SUMMARY;
    }

    @Override
    public boolean enabledFor(GroupAlertSetting s) {
        return s.isWeeklySummaryEnabled();
    }

    /** Chủ nhật của tuần cần tổng kết, hoặc rỗng nếu chưa tới lúc gửi. */
    static Optional<LocalDate> targetSunday(java.time.LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        if (today.getDayOfWeek() == DayOfWeek.SUNDAY && !now.toLocalTime().isBefore(SEND_AFTER)) {
            return Optional.of(today);
        }
        if (today.getDayOfWeek() == DayOfWeek.MONDAY) {
            return Optional.of(today.minusDays(1));
        }
        return Optional.empty();
    }

    @Override
    public List<AlertCandidate> evaluate(AlertContext ctx) {
        Optional<LocalDate> sundayOpt = targetSunday(ctx.now());
        if (sundayOpt.isEmpty()) return List.of();
        LocalDate sunday = sundayOpt.get();
        LocalDate weekStart = sunday.minusDays(6);
        LocalDate prevStart = weekStart.minusDays(7);

        List<Expense> all = expenseRepository.findByGroupIdAndExpenseDateBetween(ctx.groupId(), prevStart, sunday);
        List<Expense> week = all.stream()
                .filter(e -> e.getExpenseDate() != null && !e.getExpenseDate().isBefore(weekStart))
                .toList();
        if (week.isEmpty()) return List.of();
        List<Expense> prev = all.stream()
                .filter(e -> e.getExpenseDate() != null && e.getExpenseDate().isBefore(weekStart))
                .toList();

        BigDecimal total = sum(week);
        BigDecimal prevTotal = sum(prev);
        Integer change = prevTotal.signum() > 0
                ? total.subtract(prevTotal).multiply(BigDecimal.valueOf(100))
                    .divide(prevTotal, 0, RoundingMode.HALF_UP).intValue()
                : null;

        Map<String, BigDecimal> byCategory = new LinkedHashMap<>();
        for (Expense e : week) {
            String cat = e.getCategory() != null && e.getCategory().getName() != null ? e.getCategory().getName() : "Khác";
            byCategory.merge(cat, nz(e.getTotalAmount()), BigDecimal::add);
        }
        Map.Entry<String, BigDecimal> topCat = byCategory.entrySet().stream()
                .max(Map.Entry.comparingByValue()).orElseThrow();

        Map<String, Long> byPayer = week.stream()
                .filter(e -> e.getPayer() != null)
                .collect(Collectors.groupingBy(e -> e.getPayer().getFullName(), LinkedHashMap::new, Collectors.counting()));
        Optional<Map.Entry<String, Long>> topPayer = byPayer.entrySet().stream().max(Map.Entry.comparingByValue());

        var snapshot = debtCalculationService.calculate(ctx.groupId());
        int openDebtors = (int) snapshot.netBalances().stream()
                .map(NetBalanceDto::netBalance)
                .filter(Objects::nonNull)
                .filter(b -> b.compareTo(BigDecimal.valueOf(-1)) <= 0)
                .count();
        SmartSettlementDto smart = smartSettlementService.optimize(
                ctx.groupId(), snapshot.originalTransactionCount(), snapshot.netBalances());
        int transfers = smart.suggestions().size();

        WeeklyCommentWriter.Comment comment = commentWriter.write(ctx.groupId(), new WeeklyCommentWriter.WeeklyStats(
                total, prevTotal, change, topCat.getKey(), week.size(), openDebtors, transfers));

        List<String> lines = new ArrayList<>();
        lines.add("• Tổng chi: " + BotText.vnd(total) + " (" + week.size() + " khoản)"
                + (change != null ? (change >= 0 ? ", ↑ " : ", ↓ ") + Math.abs(change) + "% so với tuần trước" : ""));
        lines.add("• Chi nhiều nhất: " + topCat.getKey() + " " + BotText.vnd(topCat.getValue()));
        topPayer.ifPresent(p -> lines.add("• Người trả nhiều nhất: " + p.getKey() + " (" + p.getValue() + " khoản)"));
        lines.add(openDebtors > 0
                ? "• Còn " + openDebtors + " người đang nợ. Xén nợ tối ưu chỉ cần " + transfers + " lần chuyển khoản."
                : "• Cả nhóm đang sòng phẳng, không ai nợ ai.");
        lines.add("💬 " + comment.text());

        String title = "Tổng kết tuần " + weekStart.format(DM) + " – " + sunday.format(DM);
        BotCard card = AlertCards.card(AlertCards.INFO, title, lines, List.of(
                new BotCard.Option("Xem gợi ý xén nợ", "app://settlements?groupId=" + ctx.groupId())
        )).withViaAi(comment.viaAi());

        return List.of(new AlertCandidate(
                type(),
                "WEEKLY:g:" + ctx.groupId() + ":" + sunday,
                List.of(),
                true,
                true,
                card,
                title + " · " + ctx.group().getName(),
                "Tổng chi " + BotText.vnd(total) + " trong " + week.size() + " khoản. Mở nhóm để xem chi tiết.",
                Map.of("groupId", String.valueOf(ctx.groupId()))
        ));
    }

    private static BigDecimal sum(List<Expense> list) {
        return list.stream().map(Expense::getTotalAmount).map(WeeklySummaryRule::nz).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }
}
