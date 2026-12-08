package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.dto.settlement.NetBalanceDto;
import com.splitdebt.api.service.DebtCalculationService;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** /sodu — bảng số dư từng thành viên. Chỉ tra cứu nên không push cho cả nhóm. */
@Component
@RequiredArgsConstructor
public class SoDuCommand implements BotCommand {

    private final DebtCalculationService debtCalculationService;

    @Override public String name() { return "/sodu"; }
    @Override public String usage() { return "/sodu"; }
    @Override public String description() { return "Xem số dư từng thành viên"; }
    @Override public boolean mutating() { return false; }
    @Override public int order() { return 50; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return (norm.contains("so du") && !norm.contains("quy")) || norm.contains("ai no");
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        List<NetBalanceDto> balances = debtCalculationService.calculate(ctx.groupId()).netBalances();
        if (balances == null || balances.isEmpty()) {
            return BotReply.quiet(BotCard.info("Nhóm chưa có dữ liệu công nợ", List.of()));
        }
        List<String> lines = new ArrayList<>();
        for (NetBalanceDto b : balances) {
            BigDecimal net = b.netBalance() != null ? b.netBalance() : BigDecimal.ZERO;
            if (net.compareTo(BigDecimal.ONE) >= 0) {
                lines.add("• " + b.fullName() + ": +" + BotText.vnd(net) + " (được nhận)");
            } else if (net.compareTo(BigDecimal.valueOf(-1)) <= 0) {
                lines.add("• " + b.fullName() + ": -" + BotText.vnd(net.abs()) + " (đang nợ)");
            } else {
                lines.add("• " + b.fullName() + ": 0 đ (cân bằng)");
            }
        }
        return BotReply.quiet(BotCard.info("Bảng số dư hiện tại", lines));
    }
}
