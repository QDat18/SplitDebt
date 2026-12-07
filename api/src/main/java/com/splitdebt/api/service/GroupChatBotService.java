/**
 * Trách nhiệm file: Bot trợ lý tài chính thông minh kiểu Telegram trong Chat nhóm — hiểu tiếng Việt tự nhiên (/chi, /gopquy, /chiquy, /sodu, /chot, /nhacno, /quy, @bot).
 */

package com.splitdebt.api.service;

import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.dto.request.ExpenseParticipantRequest;
import com.splitdebt.api.dto.response.ExpenseResponse;
import com.splitdebt.api.dto.settlement.NetBalanceDto;
import com.splitdebt.api.dto.settlement.SmartSettlementDto;
import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.GroupFundTransactionType;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.entity.enums.SplitType;
import com.splitdebt.api.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Slf4j
public class GroupChatBotService {

    public static final String BOT_EMAIL = "bot@splitdebt.local";

    private static final Pattern SHORTHAND_TR_PATTERN =
            Pattern.compile("(?i)(?:^|\\s)(\\d+)(?:tr|m)(\\d{1,3})(?=\\s|$)");
    private static final Pattern UNIT_AMOUNT_PATTERN =
            Pattern.compile("(?i)(?:^|\\s)(\\d+(?:[.,]\\d+)?)\\s*(tr|triệu|trieu|m|cu|củ|k|ngàn|ngan|nghìn|nghin)(?=\\s|$)");
    private static final Pattern PLAIN_AMOUNT_PATTERN =
            Pattern.compile("(?i)(?:^|\\s)(\\d{1,3}(?:[.,]\\d{3})+|\\d{4,})\\s*(?:đ|d|vnd)?(?=\\s|$)");
    private static final Pattern MENTION_PATTERN =
            Pattern.compile("@([^\\s@,;.!?]+)");

    private final UserRepository userRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupMessageRepository groupMessageRepository;
    private final GroupChatPushService groupChatPushService;
    private final DebtCalculationService debtCalculationService;
    private final SmartSettlementService smartSettlementService;
    private final SettlementRepository settlementRepository;
    private final GroupFundTransactionRepository groupFundTransactionRepository;
    private final NotificationService notificationService;
    private final ExpenseService expenseService;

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
            User sender = incoming.getSender();
            String reply = buildReply(groupId, sender, text);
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

    private String buildReply(Long groupId, User sender, String rawText) {
        String text = rawText.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.startsWith("@bot")) {
            String afterBot = text.substring(4).trim();
            return routeNaturalText(groupId, sender, afterBot);
        }
        if (lower.startsWith("/chi")) {
            return handleQuickExpense(groupId, sender, text.substring(4).trim());
        }
        if (lower.startsWith("/gopquy")) {
            return handleFundContribution(groupId, sender, text.substring(7).trim());
        }
        if (lower.startsWith("/chiquy")) {
            return handleFundSpend(groupId, sender, text.substring(7).trim());
        }
        if (lower.startsWith("/sodu")) {
            return handleBalanceSummary(groupId);
        }
        if (lower.startsWith("/chot")) {
            return handleSmartSettlement(groupId);
        }
        if (lower.startsWith("/nhacno")) {
            return handleDebtNudge(groupId);
        }
        if (lower.startsWith("/quy")) {
            return handleFundSummary(groupId);
        }
        return helpText();
    }

    private String routeNaturalText(Long groupId, User sender, String body) {
        if (body.isBlank()) {
            return helpText();
        }
        String norm = normalizeVietnamese(body);
        if (norm.contains("so du") || norm.contains("ai no")) {
            return handleBalanceSummary(groupId);
        }
        if (norm.contains("chot") || norm.contains("xen no")) {
            return handleSmartSettlement(groupId);
        }
        if (norm.contains("nhac") || norm.contains("doi no")) {
            return handleDebtNudge(groupId);
        }
        if (norm.contains("gop quy")) {
            return handleFundContribution(groupId, sender, body);
        }
        if (norm.contains("chi quy")) {
            return handleFundSpend(groupId, sender, body);
        }
        if (norm.equals("quy") || norm.contains("xem quy") || norm.contains("so du quy")) {
            return handleFundSummary(groupId);
        }
        if (parseAmount(body).amount() != null) {
            return handleQuickExpense(groupId, sender, body);
        }
        return helpText();
    }

    private String handleQuickExpense(Long groupId, User sender, String args) {
        if (sender == null) {
            return "🤖 [SplitDebt Bot] Không xác định được người gửi.";
        }
        ParsedAmount parsed = parseAmount(args);
        if (parsed.amount() == null || parsed.amount().compareTo(BigDecimal.ZERO) <= 0) {
            return "🤖 [SplitDebt Bot] Mình chưa thấy số tiền hợp lệ.\n"
                    + "Ví dụ: /chi 240k Lẩu thái @Hung @Lan\n"
                    + "Hoặc: /chi 1.5tr Tiền phòng";
        }

        List<GroupMember> activeMembers = groupMemberRepository.findByGroupIdAndStatus(
                groupId, GroupMemberStatus.ACTIVE);
        if (activeMembers.isEmpty()) {
            return "🤖 [SplitDebt Bot] Nhóm chưa có thành viên hoạt động.";
        }

        List<String> mentions = extractMentions(parsed.remainingText());
        List<User> participants = new ArrayList<>();
        List<String> unmatched = new ArrayList<>();

        if (mentions.isEmpty()) {
            for (GroupMember gm : activeMembers) {
                if (gm.getUser() != null) {
                    participants.add(gm.getUser());
                }
            }
        } else {
            Set<Long> seenIds = new LinkedHashSet<>();
            for (String tag : mentions) {
                User matched = matchMember(tag, sender, activeMembers);
                if (matched != null) {
                    if (seenIds.add(matched.getId())) {
                        participants.add(matched);
                    }
                } else {
                    unmatched.add("@" + tag);
                }
            }
            if (!unmatched.isEmpty()) {
                return "🤖 [SplitDebt Bot] Mình chưa tìm thấy thành viên: "
                        + String.join(", ", unmatched)
                        + ".\nBạn kiểm tra lại tên hoặc gõ không @ để chia đều cả nhóm nhé!";
            }
        }

        String title = cleanExpenseTitle(parsed.remainingText());
        if (title.isBlank()) {
            title = "Chi tiêu nhóm";
        }
        if (title.length() > 180) {
            title = title.substring(0, 180);
        }

        CreateExpenseRequest req = new CreateExpenseRequest();
        req.setGroupId(groupId);
        req.setPayerId(sender.getId());
        req.setTitle(title);
        req.setDescription("Tạo nhanh qua SplitDebt Bot");
        req.setTotalAmount(parsed.amount());
        req.setExpenseDate(LocalDate.now());
        req.setSplitType(SplitType.EQUAL);
        req.setParticipants(participants.stream().map(u -> {
            ExpenseParticipantRequest pr = new ExpenseParticipantRequest();
            pr.setUserId(u.getId());
            return pr;
        }).toList());

        ExpenseResponse created = expenseService.createExpense(req, sender.getId());
        BigDecimal perPerson = parsed.amount().divide(
                BigDecimal.valueOf(participants.size()), 0, RoundingMode.HALF_UP);

        String memberNames = String.join(", ", participants.stream().map(User::getFullName).toList());
        return "🤖 [SplitDebt Bot] Đã tạo khoản chi mới!\n"
                + "• Khoản chi: " + created.getTitle() + "\n"
                + "• Tổng tiền: " + vnd(parsed.amount()) + " (" + sender.getFullName() + " trả)\n"
                + "• Chia đều " + participants.size() + " người (~" + vnd(perPerson) + "/người): " + memberNames;
    }

    private String handleFundContribution(Long groupId, User sender, String args) {
        ParsedAmount parsed = parseAmount(args);
        if (parsed.amount() == null || parsed.amount().compareTo(BigDecimal.ZERO) <= 0) {
            return "🤖 [SplitDebt Bot] Ví dụ góp quỹ: /gopquy 500k Đợt 1";
        }
        Group group = groupRepository.findById(groupId).orElseThrow();
        String note = cleanExpenseTitle(parsed.remainingText());
        if (note.isBlank()) note = "Góp quỹ qua Bot";

        groupFundTransactionRepository.save(GroupFundTransaction.builder()
                .group(group)
                .user(sender)
                .createdBy(sender)
                .type(GroupFundTransactionType.CONTRIBUTION)
                .amount(parsed.amount())
                .note(note)
                .build());

        return "🤖 [SplitDebt Bot] Đã ghi nhận " + sender.getFullName()
                + " góp " + vnd(parsed.amount()) + " vào Quỹ nhóm (" + note + ").\n"
                + handleFundSummary(groupId);
    }

    private String handleFundSpend(Long groupId, User sender, String args) {
        ParsedAmount parsed = parseAmount(args);
        if (parsed.amount() == null || parsed.amount().compareTo(BigDecimal.ZERO) <= 0) {
            return "🤖 [SplitDebt Bot] Ví dụ chi từ quỹ: /chiquy 200k Đổ xăng";
        }
        Group group = groupRepository.findById(groupId).orElseThrow();
        String note = cleanExpenseTitle(parsed.remainingText());
        if (note.isBlank()) note = "Chi chung từ quỹ qua Bot";

        groupFundTransactionRepository.save(GroupFundTransaction.builder()
                .group(group)
                .user(null)
                .createdBy(sender)
                .type(GroupFundTransactionType.EXPENSE_PAYOUT)
                .amount(parsed.amount())
                .note(note)
                .build());

        return "🤖 [SplitDebt Bot] Đã ghi nhận chi " + vnd(parsed.amount())
                + " từ Quỹ nhóm (" + note + ").\n"
                + handleFundSummary(groupId);
    }

    private String handleBalanceSummary(Long groupId) {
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

    private String handleSmartSettlement(Long groupId) {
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

    private String handleDebtNudge(Long groupId) {
        List<Settlement> pending = settlementRepository.findByGroupIdAndStatus(groupId, SettlementStatus.PENDING);
        if (!pending.isEmpty()) {
            StringBuilder sb = new StringBuilder("🤖 [SplitDebt Bot] Nhắc nhẹ các khoản đang chờ thanh toán:\n");
            for (Settlement s : pending) {
                sb.append("• ").append(s.getDebtor().getFullName()).append(" → ")
                        .append(s.getCreditor().getFullName()).append(": ")
                        .append(vnd(s.getAmount())).append("\n");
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

    private String handleFundSummary(Long groupId) {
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

    private String helpText() {
        return """
                🤖 [SplitDebt Bot] Trợ lý tài chính nhóm (hỗ trợ tiếng Việt tự nhiên):
                • /chi 240k Lẩu thái @Hung @Lan — Tạo khoản chi nhanh
                • /sodu — Xem số dư từng thành viên
                • /chot — Gợi ý Xén nợ tối ưu
                • /nhacno — Nhắc nợ & gửi push VietQR
                • /quy | /gopquy 500k | /chiquy 200k xăng — Quản lý Quỹ nhóm
                Mẹo: Có thể chat tự nhiên kiểu "@bot 1.5tr tiền phòng" hoặc "@bot xem số dư".""";
    }

    record ParsedAmount(BigDecimal amount, String remainingText) {}

    ParsedAmount parseAmount(String input) {
        if (input == null || input.isBlank()) {
            return new ParsedAmount(null, "");
        }
        Matcher trShort = SHORTHAND_TR_PATTERN.matcher(input);
        if (trShort.find()) {
            long millions = Long.parseLong(trShort.group(1));
            double fraction = Double.parseDouble("0." + trShort.group(2));
            long total = Math.round(millions * 1_000_000L + fraction * 1_000_000L);
            String rem = (input.substring(0, trShort.start()) + " " + input.substring(trShort.end())).trim();
            return new ParsedAmount(BigDecimal.valueOf(total), rem);
        }

        Matcher unitMatcher = UNIT_AMOUNT_PATTERN.matcher(input);
        if (unitMatcher.find()) {
            double num = Double.parseDouble(unitMatcher.group(1).replace(',', '.'));
            String unit = unitMatcher.group(2).toLowerCase(Locale.ROOT);
            long mult = (unit.startsWith("tr") || unit.equals("m") || unit.startsWith("cu") || unit.startsWith("củ"))
                    ? 1_000_000L
                    : 1_000L;
            long total = Math.round(num * mult);
            String rem = (input.substring(0, unitMatcher.start()) + " " + input.substring(unitMatcher.end())).trim();
            return new ParsedAmount(BigDecimal.valueOf(total), rem);
        }

        Matcher plainMatcher = PLAIN_AMOUNT_PATTERN.matcher(input);
        if (plainMatcher.find()) {
            String digits = plainMatcher.group(1).replace(".", "").replace(",", "");
            long total = Long.parseLong(digits);
            String rem = (input.substring(0, plainMatcher.start()) + " " + input.substring(plainMatcher.end())).trim();
            return new ParsedAmount(BigDecimal.valueOf(total), rem);
        }

        return new ParsedAmount(null, input);
    }

    private List<String> extractMentions(String text) {
        List<String> mentions = new ArrayList<>();
        Matcher m = MENTION_PATTERN.matcher(text);
        while (m.find()) {
            mentions.add(m.group(1));
        }
        return mentions;
    }

    private User matchMember(String rawTag, User sender, List<GroupMember> activeMembers) {
        String normTag = normalizeVietnamese(rawTag);
        if (normTag.isEmpty()) return null;
        if (normTag.equals("toi") || normTag.equals("tui") || normTag.equals("me")) {
            return sender;
        }
        for (GroupMember gm : activeMembers) {
            User u = gm.getUser();
            if (u == null) continue;
            String normFull = normalizeVietnamese(u.getFullName()).replace(" (khach)", "").trim();
            if (normFull.equals(normTag)) {
                return u;
            }
        }
        for (GroupMember gm : activeMembers) {
            User u = gm.getUser();
            if (u == null) continue;
            String normFull = normalizeVietnamese(u.getFullName()).replace(" (khach)", "").trim();
            for (String token : normFull.split("\\s+")) {
                if (token.equals(normTag) || token.startsWith(normTag)) {
                    return u;
                }
            }
        }
        return null;
    }

    private String cleanExpenseTitle(String text) {
        String noMentions = MENTION_PATTERN.matcher(text).replaceAll(" ");
        String cleaned = noMentions.replaceAll("\\s+", " ").trim();
        cleaned = cleaned.replaceAll("(?i)^(?:chi|chia|cho|tra|mua)\\s+", "").trim();
        cleaned = cleaned.replaceAll("(?i)\\s+(?:chia|cho)$", "").trim();
        if (cleaned.isEmpty()) return "";
        return Character.toUpperCase(cleaned.charAt(0)) + cleaned.substring(1);
    }

    String normalizeVietnamese(String raw) {
        if (raw == null) return "";
        String decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD);
        String stripped = decomposed.replaceAll("\\p{M}+", "");
        return stripped.replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT).trim();
    }

    private String vnd(BigDecimal amount) {
        if (amount == null) return "0 đ";
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.US);
        nf.setMaximumFractionDigits(0);
        return nf.format(amount.setScale(0, RoundingMode.HALF_UP)) + " đ";
    }
}
