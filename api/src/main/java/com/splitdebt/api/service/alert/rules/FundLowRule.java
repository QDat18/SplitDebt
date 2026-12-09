package com.splitdebt.api.service.alert.rules;

import com.splitdebt.api.entity.GroupAlertSetting;
import com.splitdebt.api.entity.GroupFundTransaction;
import com.splitdebt.api.entity.enums.AlertType;
import com.splitdebt.api.repository.GroupFundTransactionRepository;
import com.splitdebt.api.service.alert.*;
import com.splitdebt.api.service.bot.BotText;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * R5 – Quỹ sắp cạn.
 * Duyệt giao dịch quỹ theo thời gian, tìm giao dịch đầu tiên của đợt quỹ nằm dưới ngưỡng gần nhất.
 * Nếu hiện tại số dư vẫn dưới ngưỡng → cảnh báo với khóa gắn với giao dịch đó.
 *  - Quỹ vẫn thấp những ngày sau: cùng khóa → không báo lại.
 *  - Quỹ được góp lên trên ngưỡng rồi lại tụt: đợt mới → khóa mới → báo lại.
 *  - Nhóm chưa có giao dịch quỹ nào: không báo.
 */
@Component
@RequiredArgsConstructor
public class FundLowRule implements AlertRule {

    private final GroupFundTransactionRepository fundRepository;

    @Override
    public AlertType type() {
        return AlertType.FUND_LOW;
    }

    @Override
    public boolean enabledFor(GroupAlertSetting s) {
        return s.isFundLowEnabled();
    }

    @Override
    public List<AlertCandidate> evaluate(AlertContext ctx) {
        BigDecimal threshold = ctx.setting().getFundLowThreshold();
        if (threshold == null || threshold.signum() <= 0) return List.of();

        List<GroupFundTransaction> txs = new ArrayList<>(fundRepository.findByGroupIdOrderByCreatedAtDesc(ctx.groupId()));
        txs.sort(Comparator
                .comparing((GroupFundTransaction t) -> t.getCreatedAt() != null ? t.getCreatedAt() : LocalDateTime.MIN)
                .thenComparing(GroupFundTransaction::getId));

        // Mỗi "đợt" quỹ nằm dưới ngưỡng được đánh dấu bằng giao dịch đầu tiên đưa quỹ vào vùng thấp.
        // Quỹ góp lại lên ≥ ngưỡng thì kết thúc đợt; lần tụt sau là đợt mới → khóa mới → báo lại.
        BigDecimal balance = BigDecimal.ZERO;
        Long lastDropTxId = null;
        boolean inLowEpisode = false;
        for (GroupFundTransaction tx : txs) {
            BigDecimal amt = tx.getAmount() != null ? tx.getAmount() : BigDecimal.ZERO;
            balance = switch (tx.getType()) {
                case CONTRIBUTION -> balance.add(amt);
                case EXPENSE_PAYOUT, REFUND -> balance.subtract(amt);
            };
            if (balance.compareTo(threshold) < 0) {
                if (!inLowEpisode) {
                    lastDropTxId = tx.getId();
                    inLowEpisode = true;
                }
            } else {
                inLowEpisode = false;
            }
        }
        if (lastDropTxId == null || balance.compareTo(threshold) >= 0) {
            return List.of();
        }
        String title = "Quỹ nhóm sắp cạn";
        return List.of(new AlertCandidate(
                type(),
                "FUND_LOW:g:" + ctx.groupId() + ":tx" + lastDropTxId,
                List.of(),
                true,
                true,
                AlertCards.card(AlertCards.WARN, title, List.of(
                        "• Số dư quỹ: " + BotText.vnd(balance) + " (ngưỡng " + BotText.vnd(threshold) + ")",
                        "Mọi người góp thêm để các khoản chi chung không bị gián đoạn nhé."
                ), List.of(AlertCards.openFund(ctx.groupId()))),
                title + " · " + ctx.group().getName(),
                "Quỹ còn " + BotText.vnd(balance) + ", dưới mức " + BotText.vnd(threshold) + ".",
                Map.of("groupId", String.valueOf(ctx.groupId()))
        ));
    }
}
