package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.entity.GroupOrderSession;
import com.splitdebt.api.entity.enums.GroupOrderStatus;
import com.splitdebt.api.repository.GroupOrderSessionRepository;
import com.splitdebt.api.service.GroupOrderService;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * /dat 45k Trà sữa — thêm món của chính mình vào phiên đặt đơn đang mở.
 * Không hỏi xác nhận vì món sửa/xoá được trong màn hình đơn trước khi chốt.
 */
@Component
@RequiredArgsConstructor
public class DatCommand implements BotCommand {

    private final GroupOrderSessionRepository sessionRepository;
    private final ObjectProvider<GroupOrderService> orderServiceProvider;

    @Override public String name() { return "/dat"; }
    @Override public String usage() { return "/dat 45k Trà sữa Ô long"; }
    @Override public String description() { return "Thêm món vào đơn đang mở"; }
    @Override public boolean mutating() { return true; }
    @Override public int order() { return 20; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        boolean looksLikeOrder = norm.startsWith("dat ") || norm.contains("dat mon")
                || norm.contains("cho tui") || norm.contains("cho minh");
        return looksLikeOrder && openSession(ctx.groupId()).isPresent();
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        GroupOrderService orderService = orderServiceProvider.getIfAvailable();
        if (orderService == null) {
            return BotReply.quiet(BotCard.error("Dịch vụ Đặt đơn nhóm chưa sẵn sàng", List.of()));
        }
        Optional<GroupOrderSession> open = openSession(ctx.groupId());
        if (open.isEmpty()) {
            return BotReply.quiet(BotCard.error("Nhóm chưa có phiên đặt đơn nào đang mở",
                    List.of("Gõ /modon <tên quán> 30p để mở phiên mới nhé!")));
        }
        BotAmountParser.ParsedAmount parsed = BotAmountParser.parse(args);
        if (parsed.amount() == null || parsed.amount().signum() <= 0) {
            return BotReply.quiet(BotCard.error("Mình chưa thấy giá món", List.of("Ví dụ: /dat 45k Trà sữa Ô long")));
        }
        String itemName = parsed.remainingText()
                .replaceAll("(?i)^(?:đặt|dat|món|mon|cho tui|cho mình|cho minh)\\s+", "")
                .trim();
        if (itemName.isEmpty()) {
            return BotReply.quiet(BotCard.error("Bạn ghi thêm tên món nhé", List.of("Ví dụ: /dat 45k Trà sữa")));
        }
        GroupOrderSession session = open.get();
        orderService.addItem(session.getId(), itemName, 1, parsed.amount(), "Đặt qua Bot", ctx.sender().getId());
        return BotReply.quiet(BotCard.result("Đã thêm món vào đơn " + session.getStoreName(), List.of(
                "• Người đặt: " + ctx.sender().getFullName(),
                "• Món: " + itemName + " — " + BotText.vnd(parsed.amount()))));
    }

    private Optional<GroupOrderSession> openSession(Long groupId) {
        return sessionRepository.findFirstByGroupIdAndStatusOrderByCreatedAtDesc(groupId, GroupOrderStatus.OPEN);
    }
}
