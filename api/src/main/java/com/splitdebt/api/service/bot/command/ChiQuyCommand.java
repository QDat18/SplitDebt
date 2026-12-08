package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.entity.enums.BotActionType;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/** /chiquy 200k Đổ xăng — đề xuất chi tiền từ quỹ nhóm (cần xác nhận, không cho chi quá số dư). */
@Component
@RequiredArgsConstructor
public class ChiQuyCommand implements BotCommand {

    private final BotActionService actionService;

    @Override public String name() { return "/chiquy"; }
    @Override public String usage() { return "/chiquy 200k Đổ xăng"; }
    @Override public String description() { return "Chi tiền chung từ quỹ nhóm"; }
    @Override public boolean mutating() { return true; }
    @Override public int order() { return 90; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return norm.contains("chi quy");
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        BotAmountParser.ParsedAmount parsed = BotAmountParser.parse(args);
        if (parsed.amount() == null || parsed.amount().signum() <= 0) {
            return BotReply.quiet(BotCard.error("Mình chưa thấy số tiền chi", List.of("Ví dụ: /chiquy 200k Đổ xăng")));
        }
        BigDecimal balance = actionService.fundBalance(ctx.groupId());
        if (balance.compareTo(parsed.amount()) < 0) {
            return BotReply.quiet(BotCard.error("Quỹ không đủ tiền", List.of(
                    "• Số dư quỹ: " + BotText.vnd(balance),
                    "• Cần chi: " + BotText.vnd(parsed.amount()),
                    "Mọi người góp thêm bằng /gopquy nhé.")));
        }
        String note = ChiCommand.cleanTitle(parsed.remainingText().replaceAll("(?i)chi\\s+qu[yỹ]", " "));
        if (note.isBlank()) note = "Chi chung từ quỹ qua Bot";
        return actionService.propose(ctx, BotActionType.FUND_SPEND,
                new BotActionService.FundPayload(parsed.amount(), note),
                "Chi " + BotText.vnd(parsed.amount()) + " từ quỹ nhóm?",
                List.of("• Nội dung: " + note,
                        "• Số dư sau khi chi: " + BotText.vnd(balance.subtract(parsed.amount()))));
    }
}
