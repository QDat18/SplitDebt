package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.dto.settlement.SmartSettlementDto;
import com.splitdebt.api.entity.Settlement;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.repository.SettlementRepository;
import com.splitdebt.api.service.DebtCalculationService;
import com.splitdebt.api.service.NotificationService;
import com.splitdebt.api.service.SmartSettlementService;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /nhacno — nhắc các khoản đang chờ thanh toán và gửi push tới người nợ.
 * Giới hạn: mỗi nhóm chỉ gửi push nhắc nợ 1 lần trong 30 phút, để không bị dùng để spam.
 */
@Component
@RequiredArgsConstructor
public class NhacNoCommand implements BotCommand {

    static final Duration COOLDOWN = Duration.ofMinutes(30);

    private final SettlementRepository settlementRepository;
    private final DebtCalculationService debtCalculationService;
    private final SmartSettlementService smartSettlementService;
    private final NotificationService notificationService;

    private final Map<Long, Instant> lastNudgeByGroup = new ConcurrentHashMap<>();
    private Clock clock = Clock.systemUTC();

    void setClock(Clock clock) {
        this.clock = clock;
    }

    @Override public String name() { return "/nhacno"; }
    @Override public String usage() { return "/nhacno"; }
    @Override public String description() { return "Nhắc nợ và gửi thông báo tới người đang nợ (30 phút/lần)"; }
    @Override public boolean mutating() { return true; }
    @Override public int order() { return 70; }

    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return norm.contains("nhac no") || norm.contains("doi no");
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        Long groupId = ctx.groupId();
        List<Settlement> pending = settlementRepository.findByGroupIdAndStatus(groupId, SettlementStatus.PENDING);
        if (!pending.isEmpty()) {
            Instant now = clock.instant();
            Instant last = lastNudgeByGroup.get(groupId);
            if (last != null && now.isBefore(last.plus(COOLDOWN))) {
                long wait = Duration.between(now, last.plus(COOLDOWN)).toMinutes() + 1;
                return BotReply.quiet(BotCard.info("Nhóm vừa được nhắc nợ rồi", List.of(
                        "Để tránh làm phiền, bot chỉ gửi thông báo nhắc nợ 30 phút một lần.",
                        "Bạn thử lại sau khoảng " + wait + " phút nhé.")));
            }
            lastNudgeByGroup.put(groupId, now);
            List<String> lines = new ArrayList<>();
            for (Settlement s : pending) {
                lines.add("• " + s.getDebtor().getFullName() + " → " + s.getCreditor().getFullName()
                        + ": " + BotText.vnd(s.getAmount()));
                notificationService.createAndPush(
                        s.getDebtor(),
                        "SplitDebt Bot nhắc công nợ",
                        "Bạn có khoản " + BotText.vnd(s.getAmount()) + " cần chuyển cho " + s.getCreditor().getFullName()
                                + ". Mở app để xem mã VietQR.",
                        "SETTLEMENT_NUDGE",
                        Map.of(
                                "groupId", String.valueOf(groupId),
                                "settlementId", String.valueOf(s.getId()),
                                "tone", "POLITE"
                        )
                );
            }
            lines.add("Đã gửi thông báo nhắc tới các bạn đang nợ.");
            // Push riêng đã gửi cho từng người nợ ở trên, không cần push thêm cả nhóm.
            return BotReply.quiet(BotCard.info("Nhắc nhẹ các khoản đang chờ thanh toán", lines));
        }

        var snapshot = debtCalculationService.calculate(groupId);
        SmartSettlementDto smart = smartSettlementService.optimize(
                groupId, snapshot.originalTransactionCount(), snapshot.netBalances());
        if (smart.suggestions().isEmpty()) {
            return BotReply.quiet(BotCard.info("Cả nhóm đã sòng phẳng, không cần nhắc nợ ai!", List.of()));
        }
        List<String> lines = new ArrayList<>();
        for (var edge : smart.suggestions()) {
            lines.add("• " + edge.debtorName() + " cần chuyển " + BotText.vnd(edge.amount()) + " cho " + edge.creditorName());
        }
        lines.add("Vào mục Thanh toán để tạo giao dịch và quét VietQR nhé!");
        return BotReply.quiet(BotCard.info("Công nợ chưa chốt", lines));
    }
}
