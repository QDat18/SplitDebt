/**
 * Trách nhiệm file: Bot nhắc nợ & trợ lý công nợ kiểu Telegram ngay trong Chat nhóm (/sodu, /chot, /nhacno, /quy, /help).
 */

package com.splitdebt.api.service;

import com.splitdebt.api.dto.settlement.NetBalanceDto;
import com.splitdebt.api.dto.settlement.SmartSettlementDto;
import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class GroupChatBotService {

    public static final String BOT_EMAIL = "bot@splitdebt.local";

    private final UserRepository userRepository;
    private final GroupRepository groupRepository;
    private final GroupMessageRepository groupMessageRepository;
    private final GroupChatPushService groupChatPushService;
    private final DebtCalculationService debtCalculationService;
    private final SmartSettlementService smartSettlementService;
    private final SettlementRepository settlementRepository;
    private final GroupFundTransactionRepository groupFundTransactionRepository;
    private final NotificationService notificationService;

    @Transactional
    public void handleIfBotCommand(GroupMessage incoming) {
        if (incoming == null || incoming.getContent() == null || incoming.getGroup() == null) {
            return;
        }
        if (incoming.getSender() != null && BOT_EMAIL.equalsIgnoreCase(incoming.getSender().getEmail())) {
            return;
        }
        String text = incoming.getContent().trim();
        String lower = text.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("/") && !lower.startsWith("@bot")) {
            return;
        }

        try {
            Long groupId = incoming.getGroup().getId();
            String reply = buildReply(groupId, lower);
            if (reply == null || reply.isBlank()) {
                return;
            }
            User botUser = getOrCreateBotUser();
            Group group = groupRepository.findById(groupId).orElse(incoming.getGroup());
            GroupMessage botMsg = groupMessageRepository.save(GroupMessage.builder()
                    .group(group)
                    .sender(botUser)
                    .content(reply)
                    .clientMessageId(UUID.randomUUID().toString())
                    .build());
            groupChatPushService.notifyNewMessage(botMsg);
        } catch (Exception ex) {
            log.warn("Bot chat command warning: {}", ex.getMessage());
        }
    }

    private User getOrCreateBotUser() {
        return userRepository.findByEmail(BOT_EMAIL)
                .orElseGet(() -> userRepository.save(User.builder()
                        .fullName("SplitDebt Bot")
                        .email(BOT_EMAIL)
                        .passwordHash("BOT_NO_LOGIN")
                        .guest(false)
                        .build()));
    }

    private String buildReply(Long groupId, String lowerCmd) {
        if (lowerCmd.startsWith("/sodu")) {
            var snapshot = debtCalculationService.calculate(groupId);
            List<NetBalanceDto> balances = snapshot.netBalances();
            if (balances == null || balances.isEmpty()) {
                return "🤖 [SplitDebt Bot] Nhóm chưa có dữ liệu công nợ.";
            }
            StringBuilder sb = new StringBuilder("🤖 [SplitDebt Bot] Bảng số dư hiện tại:\n");
            for (NetBalanceDto b : balances) {
                BigDecimal net = b.netBalance() != null ? b.netBalance() : BigDecimal.ZERO;
                if (net.compareTo(BigDecimal.ONE) >= 0) {
                    sb.append("• ").append(b.fullName()).append(": +").append(vnd(net)).append(" (được nhận)\n");
                } else if (net.compareTo(BigDecimal.valueOf(-1)) <= 0) {
                    sb.append("• ").append(b.fullName()).append(": -").append(vnd(net.abs())).append(" (đang nợ)\n");
                } else {
                    sb.append("• ").append(b.fullName()).append(": 0 đ (cân bằng)\n");
                }
            }
            return sb.toString().trim();
        }

        if (lowerCmd.startsWith("/chot")) {
            var snapshot = debtCalculationService.calculate(groupId);
            SmartSettlementDto smart = smartSettlementService.optimize(
                    groupId,
                    snapshot.originalTransactionCount(),
                    snapshot.netBalances()
            );
            if (smart.suggestions().isEmpty()) {
                return "🤖 [SplitDebt Bot] Nhóm đã cân bằng 100%, không còn ai nợ ai!";
            }
            StringBuilder sb = new StringBuilder("🤖 [SplitDebt Bot] Gợi ý Xén nợ tối ưu:\n");
            for (var edge : smart.suggestions()) {
                sb.append("• ")
                        .append(edge.debtorName())
                        .append(" → ")
                        .append(edge.creditorName())
                        .append(": ")
                        .append(vnd(edge.amount()))
                        .append("\n");
            }
            sb.append("Mở mục Thanh toán để quét VietQR chốt sổ nhé!");
            return sb.toString().trim();
        }

        if (lowerCmd.startsWith("/nhacno")) {
            List<Settlement> pending = settlementRepository.findByGroupIdAndStatus(groupId, SettlementStatus.PENDING);
            if (!pending.isEmpty()) {
                StringBuilder sb = new StringBuilder("🤖 [SplitDebt Bot] Nhắc nhẹ các khoản đang chờ thanh toán:\n");
                for (Settlement s : pending) {
                    String line = "• " + s.getDebtor().getFullName() + " → "
                            + s.getCreditor().getFullName() + ": " + vnd(s.getAmount());
                    sb.append(line).append("\n");
                    notificationService.createAndPush(
                            s.getDebtor(),
                            "SplitDebt Bot nhắc công nợ",
                            "Bạn có khoản " + vnd(s.getAmount()) + " cần chuyển cho " + s.getCreditor().getFullName(),
                            "SETTLEMENT_NUDGE",
                            Map.of(
                                    "groupId", String.valueOf(groupId),
                                    "settlementId", String.valueOf(s.getId()),
                                    "tone", "POLITE"
                            )
                    );
                }
                sb.append("Đã gửi thông báo nhắc kèm VietQR tới các bạn liên quan!");
                return sb.toString().trim();
            }

            var snapshot = debtCalculationService.calculate(groupId);
            SmartSettlementDto smart = smartSettlementService.optimize(
                    groupId,
                    snapshot.originalTransactionCount(),
                    snapshot.netBalances()
            );
            if (smart.suggestions().isEmpty()) {
                return "🤖 [SplitDebt Bot] Cả nhóm đã sòng phẳng hết rồi, không cần nhắc nợ ai!";
            }
            StringBuilder sb = new StringBuilder("🤖 [SplitDebt Bot] Nhắc nhẹ công nợ chưa chốt:\n");
            for (var edge : smart.suggestions()) {
                sb.append("• ")
                        .append(edge.debtorName())
                        .append(" cần chuyển ")
                        .append(vnd(edge.amount()))
                        .append(" cho ")
                        .append(edge.creditorName())
                        .append("\n");
            }
            sb.append("Vào mục Thanh toán để tạo giao dịch và quét VietQR nhé!");
            return sb.toString().trim();
        }

        if (lowerCmd.startsWith("/quy")) {
            List<GroupFundTransaction> txs = groupFundTransactionRepository.findByGroupIdOrderByCreatedAtDesc(groupId);
            BigDecimal contributed = BigDecimal.ZERO;
            BigDecimal spent = BigDecimal.ZERO;
            BigDecimal refunded = BigDecimal.ZERO;
            for (GroupFundTransaction tx : txs) {
                BigDecimal amt = tx.getAmount() != null ? tx.getAmount() : BigDecimal.ZERO;
                switch (tx.getType()) {
                    case CONTRIBUTION -> contributed = contributed.add(amt);
                    case EXPENSE_PAYOUT -> spent = spent.add(amt);
                    case REFUND -> refunded = refunded.add(amt);
                }
            }
            BigDecimal balance = contributed.subtract(spent).subtract(refunded);
            return "🤖 [SplitDebt Bot] Quỹ nhóm hiện tại:\n"
                    + "• Số dư quỹ: " + vnd(balance) + "\n"
                    + "• Tổng góp: " + vnd(contributed) + "\n"
                    + "• Đã chi chung: " + vnd(spent) + "\n"
                    + "• Đã hoàn trả: " + vnd(refunded);
        }

        return """
                🤖 [SplitDebt Bot] Lệnh hỗ trợ nhanh trong nhóm:
                • /sodu — Xem số dư từng thành viên
                • /chot — Xem gợi ý Xén nợ tối ưu
                • /nhacno — Bot nhắc nợ & gửi push VietQR
                • /quy — Xem số dư Quỹ nhóm (Thủ quỹ ảo)""";
    }

    private String vnd(BigDecimal amount) {
        if (amount == null) return "0 đ";
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.US);
        nf.setMaximumFractionDigits(0);
        return nf.format(amount.setScale(0, RoundingMode.HALF_UP)) + " đ";
    }
}
