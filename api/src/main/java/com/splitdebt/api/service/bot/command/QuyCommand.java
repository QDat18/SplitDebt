package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.entity.GroupFundTransaction;
import com.splitdebt.api.repository.GroupFundTransactionRepository;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/** /quy — xem tình hình quỹ nhóm. */
@Component
@RequiredArgsConstructor
public class QuyCommand implements BotCommand {

    private final GroupFundTransactionRepository fundRepository;

    @Override public String name() { return "/quy"; }
    @Override public String usage() { return "/quy"; }
    @Override public String description() { return "Xem số dư quỹ nhóm"; }
    @Override public boolean mutating() { return false; }
    @Override public int order() { return 100; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return norm.equals("quy") || norm.contains("xem quy") || norm.contains("so du quy");
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        BigDecimal contributed = BigDecimal.ZERO, spent = BigDecimal.ZERO, refunded = BigDecimal.ZERO;
        for (GroupFundTransaction tx : fundRepository.findByGroupIdOrderByCreatedAtDesc(ctx.groupId())) {
            BigDecimal amt = tx.getAmount() != null ? tx.getAmount() : BigDecimal.ZERO;
            switch (tx.getType()) {
                case CONTRIBUTION -> contributed = contributed.add(amt);
                case EXPENSE_PAYOUT -> spent = spent.add(amt);
                case REFUND -> refunded = refunded.add(amt);
            }
        }
        BigDecimal balance = contributed.subtract(spent).subtract(refunded);
        return BotReply.quiet(BotCard.info("Quỹ nhóm hiện tại", List.of(
                "• Số dư quỹ: " + BotText.vnd(balance),
                "• Tổng góp: " + BotText.vnd(contributed),
                "• Đã chi chung: " + BotText.vnd(spent),
                "• Đã hoàn trả: " + BotText.vnd(refunded))));
    }
}
