package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.dto.settlement.SmartSettlementDto;
import com.splitdebt.api.service.DebtCalculationService;
import com.splitdebt.api.service.SmartSettlementService;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** /chot — gợi ý xén nợ với ít giao dịch nhất. */
@Component
@RequiredArgsConstructor
public class ChotCommand implements BotCommand {

    private final DebtCalculationService debtCalculationService;
    private final SmartSettlementService smartSettlementService;

    @Override public String name() { return "/chot"; }
    @Override public String usage() { return "/chot"; }
    @Override public String description() { return "Gợi ý xén nợ tối ưu"; }
    @Override public boolean mutating() { return false; }
    @Override public int order() { return 60; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return norm.contains("chot") || norm.contains("xen no");
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        var snapshot = debtCalculationService.calculate(ctx.groupId());
        SmartSettlementDto smart = smartSettlementService.optimize(
                ctx.groupId(), snapshot.originalTransactionCount(), snapshot.netBalances());
        if (smart.suggestions().isEmpty()) {
            return BotReply.quiet(BotCard.info("Nhóm đã cân bằng, không còn ai nợ ai!", List.of()));
        }
        List<String> lines = new ArrayList<>();
        for (var edge : smart.suggestions()) {
            lines.add("• " + edge.debtorName() + " → " + edge.creditorName() + ": " + BotText.vnd(edge.amount()));
        }
        lines.add("Mở mục Thanh toán để quét VietQR chốt sổ nhé!");
        return BotReply.quiet(BotCard.info("Gợi ý xén nợ tối ưu", lines));
    }
}
