package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.entity.enums.BotActionType;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** /gopquy 500k Đợt 1 — đề xuất ghi nhận bạn góp tiền vào quỹ nhóm (cần xác nhận). */
@Component
@RequiredArgsConstructor
public class GopQuyCommand implements BotCommand {

    private final BotActionService actionService;

    @Override public String name() { return "/gopquy"; }
    @Override public String usage() { return "/gopquy 500k Đợt 1"; }
    @Override public String description() { return "Ghi nhận bạn góp tiền vào quỹ nhóm"; }
    @Override public boolean mutating() { return true; }
    @Override public int order() { return 80; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return norm.contains("gop quy");
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        BotAmountParser.ParsedAmount parsed = BotAmountParser.parse(args);
        if (parsed.amount() == null || parsed.amount().signum() <= 0) {
            return BotReply.quiet(BotCard.error("Mình chưa thấy số tiền góp", List.of("Ví dụ: /gopquy 500k Đợt 1")));
        }
        if (parsed.amount().compareTo(BotAmountParser.MAX_AMOUNT) > 0) {
            return BotReply.quiet(BotCard.error("Số tiền quá lớn", List.of("Bạn kiểm tra lại số tiền nhé.")));
        }
        String note = ChiCommand.cleanTitle(parsed.remainingText().replaceAll("(?i)g[oó]p\\s+qu[yỹ]", " "));
        if (note.isBlank()) note = "Góp quỹ qua Bot";
        return actionService.propose(ctx, BotActionType.FUND_CONTRIBUTION,
                new BotActionService.FundPayload(parsed.amount(), note),
                "Ghi nhận " + ctx.sender().getFullName() + " góp " + BotText.vnd(parsed.amount()) + " vào quỹ?",
                List.of("• Ghi chú: " + note));
    }
}
