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
 * R2 – Đã trả, chờ xác nhận lâu.
 * Khoản PAID (người nợ đã bấm "đã trả") mà sau pendingConfirmDays ngày người nhận vẫn chưa xác nhận
 * → nhắc RIÊNG người nhận tiền bấm "Đã nhận tiền".
 */
@Component
@RequiredArgsConstructor
public class PendingConfirmationRule implements AlertRule {

    private final SettlementRepository settlementRepository;

    @Override
    public AlertType type() {
        return AlertType.PENDING_CONFIRMATION;
    }

    @Override
    public boolean enabledFor(GroupAlertSetting s) {
        return s.isPendingConfirmEnabled();
    }

    @Override
    public List<AlertCandidate> evaluate(AlertContext ctx) {
        int days = Math.max(1, ctx.setting().getPendingConfirmDays());
        List<AlertCandidate> out = new ArrayList<>();
        for (Settlement s : settlementRepository.findByGroupIdAndStatus(ctx.groupId(), SettlementStatus.PAID)) {
            if (s.getPaidAt() == null || s.getConfirmedAt() != null || s.getDebtor() == null || s.getCreditor() == null) {
                continue;
            }
            long age = Duration.between(s.getPaidAt(), ctx.now()).toDays();
            if (age < days) continue;
            Long creditorId = s.getCreditor().getId();
            if (!ctx.isActiveMember(creditorId)) continue;

            long period = age / days;
            String amount = BotText.vnd(s.getAmount());
            String debtor = s.getDebtor().getFullName();
            out.add(new AlertCandidate(
                    type(),
                    "PENDING_CONFIRM:s:" + s.getId() + ":p" + period,
                    List.of(creditorId),
                    false,
                    false,
                    AlertCards.card(AlertCards.WARN, "Có khoản tiền chờ bạn xác nhận", List.of(
                            "• " + debtor + " đã báo chuyển " + amount + " cho bạn",
                            "• Đã " + age + " ngày bạn chưa bấm \"Đã nhận tiền\"",
                            "Kiểm tra tài khoản rồi xác nhận để sổ nợ cập nhật nhé."
                    ), List.of(AlertCards.openSettlements(ctx.groupId()))),
                    "Chờ xác nhận nhận tiền · " + ctx.group().getName(),
                    debtor + " đã báo chuyển " + amount + " cho bạn " + age + " ngày trước. Bạn xác nhận giúp nhé.",
                    Map.of("groupId", String.valueOf(ctx.groupId()), "settlementId", String.valueOf(s.getId()))
            ));
        }
        return out;
    }
}
