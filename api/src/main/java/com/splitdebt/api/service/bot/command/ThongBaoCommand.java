package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.entity.enums.GroupPostType;
import com.splitdebt.api.service.GroupBoardService;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;

/** /thongbao Họp 8h tối — đăng thông báo lên Bảng tin (Bảng tin tự gửi push cho cả nhóm). */
@Component
@RequiredArgsConstructor
public class ThongBaoCommand implements BotCommand {

    private final ObjectProvider<GroupBoardService> boardServiceProvider;

    @Override public String name() { return "/thongbao"; }
    @Override public String usage() { return "/thongbao Họp 8h tối"; }
    @Override public String description() { return "Đăng thông báo lên Bảng tin và báo cả nhóm"; }
    @Override public boolean mutating() { return true; }
    @Override public int order() { return 40; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return norm.startsWith("thong bao");
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        GroupBoardService boardService = boardServiceProvider.getIfAvailable();
        if (boardService == null) {
            return BotReply.quiet(BotCard.error("Dịch vụ Bảng tin nhóm chưa sẵn sàng", List.of()));
        }
        String title = args == null ? "" : args.trim().replaceAll("(?i)^(?:thông báo|thong bao)\\s+", "").trim();
        if (title.isEmpty()) {
            return BotReply.quiet(BotCard.error("Bạn nhập nội dung thông báo nhé",
                    List.of("Ví dụ: /thongbao Tối nay 8h họp chốt lịch Đà Lạt")));
        }
        boardService.createPost(ctx.groupId(), ctx.sender(), new GroupBoardService.CreatePostCommand(
                GroupPostType.ANNOUNCEMENT, title, null, false, false, false, false, null, List.of()));
        return BotReply.quiet(BotCard.result("Đã đăng thông báo lên Bảng tin", List.of("• " + title)));
    }
}
