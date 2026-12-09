package com.splitdebt.api.service.alert.rules;

import com.splitdebt.api.entity.GroupAlertSetting;
import com.splitdebt.api.entity.Settlement;
import com.splitdebt.api.entity.enums.AlertType;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.repository.SettlementRepository;
import com.splitdebt.api.service.alert.*;
import com.splitdebt.api.service.bot.BotText;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * R1 – Nợ quá hạn.
 * Khoản thanh toán PENDING có requestedAt cũ hơn overdueDays ngày → nhắc RIÊNG người nợ
 * (không đăng vào chat nhóm để người nợ không ngại trước cả nhóm).
 * Nhắc lại mỗi overdueDays ngày: khóa chống lặp gồm "chu kỳ" = số ngày quá hạn / overdueDays.
 */
@Component
@RequiredArgsConstructor
public class OverdueDebtRule implements AlertRule {

    private final SettlementRepository settlementRepository;

    @Override
    public AlertType type() {
        return AlertType.OVERDUE_DEBT;
    }

    @Override
    public boolean enabledFor(GroupAlertSetting s) {
        return s.isOverdueEnabled();
    }

    @Override
    public List<AlertCandidate> evaluate(AlertContext ctx) {
        int days = Math.max(1, ctx.setting().getOverdueDays());
        List<AlertCandidate> out = new ArrayList<>();
        for (Settlement s : settlementRepository.findByGroupIdAndStatus(ctx.groupId(), SettlementStatus.PENDING)) {
            if (s.getRequestedAt() == null || s.getDebtor() == null || s.getCreditor() == null) continue;
            long age = Duration.between(s.getRequestedAt(), ctx.now()).toDays();
            if (age < days) continue;
            Long debtorId = s.getDebtor().getId();
            if (!ctx.isActiveMember(debtorId)) continue;

            long period = age / days;
            String amount = BotText.vnd(s.getAmount());
            String creditor = s.getCreditor().getFullName();
            out.add(new AlertCandidate(
                    type(),
                    "OVERDUE:s:" + s.getId() + ":p" + period,
                    List.of(debtorId),
                    false,
                    false,
                    AlertCards.card(AlertCards.WARN, "Bạn có khoản nợ quá hạn", List.of(
                            "• Cần chuyển " + amount + " cho " + creditor,
                            "• Đã " + age + " ngày kể từ khi tạo yêu cầu thanh toán",
                            "Mở mục Thanh toán để quét VietQR nhé."
                    ), List.of(AlertCards.openSettlements(ctx.groupId()))),
                    "Nhắc nợ quá hạn · " + ctx.group().getName(),
                    "Bạn còn khoản " + amount + " cần chuyển cho " + creditor + " (" + age + " ngày).",
                    Map.of("groupId", String.valueOf(ctx.groupId()), "settlementId", String.valueOf(s.getId()))
            ));
        }
        return out;
    }
}
