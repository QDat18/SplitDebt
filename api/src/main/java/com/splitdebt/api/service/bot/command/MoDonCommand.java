package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.entity.enums.ShippingSplitMode;
import com.splitdebt.api.service.GroupOrderService;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** /modon Phúc Long 30p — mở phiên đặt đơn nhóm. */
@Component
@RequiredArgsConstructor
public class MoDonCommand implements BotCommand {

    private static final Pattern MINUTES = Pattern.compile("(?i)\\s+(\\d{1,3})\\s*(?:p|phút|phut|min)\\s*$");

    /** ObjectProvider để tránh phụ thuộc vòng: GroupOrderService cũng gọi ngược lại bot. */
    private final ObjectProvider<GroupOrderService> orderServiceProvider;

    @Override public String name() { return "/modon"; }
    @Override public String usage() { return "/modon Phúc Long 30p"; }
    @Override public String description() { return "Mở phiên đặt đơn nhóm"; }
    @Override public boolean mutating() { return true; }
    @Override public int order() { return 10; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return norm.contains("mo don") || norm.startsWith("dat don");
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        GroupOrderService orderService = orderServiceProvider.getIfAvailable();
        if (orderService == null) {
            return BotReply.quiet(BotCard.error("Dịch vụ Đặt đơn nhóm chưa sẵn sàng", List.of()));
        }
        String cleaned = args == null ? "" : args.trim()
                .replaceAll("(?i)^(?:mở đơn|mo don|đặt đơn|dat don)\\s+", "")
                .trim();
        int minutes = 30;
        Matcher m = MINUTES.matcher(" " + cleaned);
        if (m.find()) {
            minutes = Math.max(5, Math.min(180, Integer.parseInt(m.group(1))));
            cleaned = (" " + cleaned).substring(0, m.start()).trim();
        }
        if (cleaned.isEmpty()) {
            return BotReply.quiet(BotCard.error("Bạn nhập tên quán giúp mình nhé", List.of("Ví dụ: /modon Phúc Long 30p")));
        }
        var created = orderService.createSession(
                ctx.groupId(), cleaned, null, ShippingSplitMode.PROPORTIONAL, minutes, ctx.sender().getId());
        return BotReply.announce(BotCard.result("Đã mở phiên đặt đơn #" + created.id(), List.of(
                "• Quán: " + created.storeName(),
                "• Hạn gom món: " + minutes + " phút",
                "Thành viên gõ /dat <giá> <tên món> để thêm món ngay!")));
    }
}
