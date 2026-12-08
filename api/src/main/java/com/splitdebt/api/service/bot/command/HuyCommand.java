package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.entity.BotPendingAction;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** /huy — hoàn tác việc gần nhất bạn đã xác nhận qua bot (trong 10 phút). */
@Component
@RequiredArgsConstructor
public class HuyCommand implements BotCommand {

    private final BotActionService actionService;

    @Override public String name() { return "/huy"; }
    @Override public List<String> aliases() { return List.of("/hoantac", "/undo"); }
    @Override public String usage() { return "/huy"; }
    @Override public String description() { return "Hoàn tác việc bạn vừa làm qua bot (trong 10 phút)"; }
    @Override public boolean mutating() { return true; }
    @Override public int order() { return 1100; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return norm.equals("huy") || norm.contains("hoan tac") || norm.contains("huy lenh");
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        BotPendingAction undone = actionService.undoLatestFor(ctx.groupId(), ctx.sender().getId());
        return BotReply.announce(BotCard.result(ctx.sender().getFullName() + " đã hoàn tác",
                List.of("• " + actionService.describe(undone))));
    }
}
