package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.entity.enums.GroupPostType;
import com.splitdebt.api.service.GroupBoardService;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** /vote Ăn gì? | Lẩu | Nướng — tạo bình chọn trên Bảng tin nhóm. */
@Component
@RequiredArgsConstructor
public class VoteCommand implements BotCommand {

    private final ObjectProvider<GroupBoardService> boardServiceProvider;

    @Override public String name() { return "/vote"; }
    @Override public String usage() { return "/vote Ăn gì? | Lẩu | Nướng"; }
    @Override public String description() { return "Tạo bình chọn trên Bảng tin"; }
    @Override public boolean mutating() { return true; }
    @Override public int order() { return 30; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return norm.contains("tao vote") || norm.contains("binh chon") || norm.startsWith("vote ");
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        GroupBoardService boardService = boardServiceProvider.getIfAvailable();
        if (boardService == null) {
            return BotReply.quiet(BotCard.error("Dịch vụ Bảng tin nhóm chưa sẵn sàng", List.of()));
        }
        String cleaned = args == null ? "" : args.trim()
                .replaceAll("(?i)^(?:tạo vote|tao vote|bình chọn|binh chon|vote)\\s+", "")
                .trim();
        List<String> parts;
        if (cleaned.contains("|")) {
            parts = Arrays.stream(cleaned.split("\\|")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        } else if (cleaned.contains(":")) {
            int idx = cleaned.indexOf(':');
            parts = new ArrayList<>();
            String q = cleaned.substring(0, idx).trim();
            if (!q.isEmpty()) parts.add(q);
            parts.addAll(Arrays.stream(cleaned.substring(idx + 1).split(","))
                    .map(String::trim).filter(s -> !s.isEmpty()).toList());
        } else {
            parts = List.of();
        }
        if (parts.size() < 3) {
            return BotReply.quiet(BotCard.error("Cú pháp tạo bình chọn", List.of(
                    "/vote Ăn gì tối nay? | Lẩu Thái | Nướng BBQ | Ốc",
                    "Hoặc: @bot tạo vote Tối nay ăn gì: Lẩu, Nướng, Ốc")));
        }
        String question = parts.get(0);
        List<String> options = parts.subList(1, parts.size());
        boardService.createPost(ctx.groupId(), ctx.sender(), new GroupBoardService.CreatePostCommand(
                GroupPostType.POLL, question, null, false, false, false, true, null, options));
        return BotReply.announce(BotCard.result("Đã tạo bình chọn trên Bảng tin",
                List.of("• \"" + question + "\" (" + options.size() + " phương án)")));
    }
}
