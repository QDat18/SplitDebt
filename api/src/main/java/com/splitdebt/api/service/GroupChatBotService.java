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
import com.splitdebt.api.entity.enums.GroupOrderStatus;
import com.splitdebt.api.entity.enums.GroupPostType;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.entity.enums.ShippingSplitMode;
import com.splitdebt.api.entity.enums.SplitType;
import com.splitdebt.api.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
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
    private final GroupOrderSessionRepository groupOrderSessionRepository;
    private final ObjectProvider<GroupOrderService> groupOrderServiceProvider;
    private final ObjectProvider<GroupBoardService> groupBoardServiceProvider;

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

    @Transactional
    public void postBotNotice(Group group, String content) {
        if (group == null || content == null || content.isBlank()) {
            return;
        }
        try {
            User botUser = getOrCreateBotUser();
            GroupMessage botMsg = groupMessageRepository.save(GroupMessage.builder()
                    .group(group)
                    .sender(botUser)
                    .content(content.trim())
                    .clientMessageId(UUID.randomUUID().toString())
                    .build());
            groupChatPushService.notifyNewMessage(botMsg);
        } catch (Exception ex) {
            log.warn("Bot notice post warning: {}", ex.getMessage());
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
        if (lower.startsWith("/modon")) {
            return handleOpenGroupOrder(groupId, sender, text.substring(6).trim());
        }
        if (lower.startsWith("/dat")) {
            return handleAddGroupOrderItem(groupId, sender, text.substring(4).trim());
        }
        if (lower.startsWith("/vote")) {
            return handleCreatePoll(groupId, sender, text.substring(5).trim());
        }
        if (lower.startsWith("/thongbao")) {
            return handleCreateAnnouncement(groupId, sender, text.substring(9).trim());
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
        if (norm.contains("mo don") || norm.startsWith("dat don")) {
            return handleOpenGroupOrder(groupId, sender, body);
        }
        if (norm.startsWith("dat ") || norm.contains("dat mon") || norm.contains("cho tui") || norm.contains("cho minh")) {
            if (groupOrderSessionRepository.findFirstByGroupIdAndStatusOrderByCreatedAtDesc(groupId, GroupOrderStatus.OPEN).isPresent()) {
                return handleAddGroupOrderItem(groupId, sender, body);
            }
        }
        if (norm.contains("tao vote") || norm.contains("binh chon") || norm.startsWith("vote ")) {
            return handleCreatePoll(groupId, sender, body);
        }
        if (norm.startsWith("thong bao")) {
            return handleCreateAnnouncement(groupId, sender, body);
        }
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

    private String handleOpenGroupOrder(Long groupId, User sender, String args) {
        if (sender == null) {
            return "🤖 [SplitDebt Bot] Không xác định được người gửi.";
        }
        GroupOrderService orderService = groupOrderServiceProvider.getIfAvailable();
        if (orderService == null) {
            return "🤖 [SplitDebt Bot] Dịch vụ Đặt đơn nhóm chưa sẵn sàng.";
        }
        String cleaned = args == null ? "" : args.trim()
                .replaceAll("(?i)^(?:mở đơn|mo don|đặt đơn|dat don)\\s+", "")
                .trim();
        int minutes = 30;
        Matcher minMatcher = Pattern.compile("(?i)\\s+(\\d{1,3})\\s*(?:p|phút|phut|min)\\s*$").matcher(cleaned);
        if (minMatcher.find()) {
            minutes = Math.max(5, Math.min(180, Integer.parseInt(minMatcher.group(1))));
            cleaned = cleaned.substring(0, minMatcher.start()).trim();
        }
        if (cleaned.isEmpty()) {
            return "🤖 [SplitDebt Bot] Bạn nhập tên quán giúp mình nhé.\nVí dụ: /modon Phúc Long 30p";
        }
        var created = orderService.createSession(
                groupId, cleaned, null, ShippingSplitMode.PROPORTIONAL, minutes, sender.getId()
        );
        return "🤖 [SplitDebt Bot] Đã mở phiên đặt đơn #" + created.id() + "!\n"
                + "• Quán: " + created.storeName() + "\n"
                + "• Hạn gom món: " + minutes + " phút\n"
                + "Thành viên gõ /dat <giá> <tên món> để thêm món ngay!";
    }

    private String handleAddGroupOrderItem(Long groupId, User sender, String args) {
        if (sender == null) {
            return "🤖 [SplitDebt Bot] Không xác định được người gửi.";
        }
        GroupOrderService orderService = groupOrderServiceProvider.getIfAvailable();
        if (orderService == null) {
            return "🤖 [SplitDebt Bot] Dịch vụ Đặt đơn nhóm chưa sẵn sàng.";
        }
        Optional<GroupOrderSession> openOpt = groupOrderSessionRepository
                .findFirstByGroupIdAndStatusOrderByCreatedAtDesc(groupId, GroupOrderStatus.OPEN);
        if (openOpt.isEmpty()) {
            return "🤖 [SplitDebt Bot] Hiện nhóm chưa có phiên đặt đơn nào đang mở.\n"
                    + "Gõ /modon <tên quán> 30p để mở phiên mới nhé!";
        }
        ParsedAmount parsed = parseAmount(args);
        if (parsed.amount() == null || parsed.amount().compareTo(BigDecimal.ZERO) <= 0) {
            return "🤖 [SplitDebt Bot] Mình chưa thấy giá món.\nVí dụ: /dat 45k Trà sữa Ô long";
        }
        String itemName = parsed.remainingText()
                .replaceAll("(?i)^(?:đặt|dat|món|mon|cho tui|cho mình|cho minh)\\s+", "")
                .trim();
        if (itemName.isEmpty()) {
            return "🤖 [SplitDebt Bot] Bạn ghi thêm tên món nhé (VD: /dat 45k Trà sữa).";
        }
        GroupOrderSession session = openOpt.get();
        orderService.addItem(session.getId(), itemName, 1, parsed.amount(), "Đặt qua Bot", sender.getId());
        return "🤖 [SplitDebt Bot] Đã thêm món vào đơn " + session.getStoreName() + "!\n"
                + "• Người đặt: " + sender.getFullName() + "\n"
                + "• Món: " + itemName + " — " + vnd(parsed.amount());
    }

    private String handleCreatePoll(Long groupId, User sender, String args) {
        if (sender == null) {
            return "🤖 [SplitDebt Bot] Không xác định được người gửi.";
        }
        GroupBoardService boardService = groupBoardServiceProvider.getIfAvailable();
        if (boardService == null) {
            return "🤖 [SplitDebt Bot] Dịch vụ Bảng tin nhóm chưa sẵn sàng.";
        }
        String cleaned = args == null ? "" : args.trim()
                .replaceAll("(?i)^(?:tạo vote|tao vote|bình chọn|binh chon|vote)\\s+", "")
                .trim();
        List<String> parts;
        if (cleaned.contains("|")) {
            parts = Arrays.stream(cleaned.split("\\|"))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        } else if (cleaned.contains(":")) {
            int idx = cleaned.indexOf(':');
            String q = cleaned.substring(0, idx).trim();
            List<String> opts = Arrays.stream(cleaned.substring(idx + 1).split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
            parts = new ArrayList<>();
            if (!q.isEmpty()) parts.add(q);
            parts.addAll(opts);
        } else {
            parts = List.of();
        }
        if (parts.size() < 3) {
            return "🤖 [SplitDebt Bot] Cú pháp tạo bình chọn:\n"
                    + "/vote Ăn gì tối nay? | Lẩu Thái | Nướng BBQ | Ốc\n"
                    + "Hoặc: @bot tạo vote Tối nay ăn gì: Lẩu, Nướng, Ốc";
        }
        String question = parts.get(0);
        List<String> options = parts.subList(1, parts.size());
        boardService.createPost(
                groupId,
                sender,
                new GroupBoardService.CreatePostCommand(
                        GroupPostType.POLL, question, null, false, false, false, true, null, options
                )
        );
        return "🤖 [SplitDebt Bot] Đã tạo bình chọn trên Bảng tin nhóm: \"" + question + "\" (" + options.size() + " phương án)!";
    }

    private String handleCreateAnnouncement(Long groupId, User sender, String args) {
        if (sender == null) {
            return "🤖 [SplitDebt Bot] Không xác định được người gửi.";
        }
        GroupBoardService boardService = groupBoardServiceProvider.getIfAvailable();
        if (boardService == null) {
            return "🤖 [SplitDebt Bot] Dịch vụ Bảng tin nhóm chưa sẵn sàng.";
        }
        String title = args == null ? "" : args.trim()
                .replaceAll("(?i)^(?:thông báo|thong bao)\\s+", "")
                .trim();
        if (title.isEmpty()) {
            return "🤖 [SplitDebt Bot] Bạn nhập nội dung thông báo nhé.\nVí dụ: /thongbao Tối nay 8h họp chốt lịch Đà Lạt";
        }
        boardService.createPost(
                groupId,
                sender,
                new GroupBoardService.CreatePostCommand(
                        GroupPostType.ANNOUNCEMENT, title, null, false, false, false, false, null, List.of()
                )
        );
        return "🤖 [SplitDebt Bot] Đã đăng thông báo lên Bảng tin & gửi push tới cả nhóm!";
    }

    private String helpText() {
        return """
                🤖 [SplitDebt Bot] Trợ lý hành động nhóm (Agent tiếng Việt):
                • /chi 240k Lẩu thái @Hung @Lan — Tạo khoản chi nhanh
                • /modon Phúc Long 30p — Mở phiên đặt đơn nhóm
                • /dat 45k Trà sữa Ô long — Thêm món vào đơn đang mở
                • /vote Ăn gì? | Lẩu | Nướng — Tạo bình chọn trên Bảng tin
                • /thongbao Họp 8h tối — Đăng thông báo & push cả nhóm
                • /quy | /gopquy 500k | /chiquy 200k — Quản lý Quỹ nhóm
                • /sodu | /chot | /nhacno — Số dư, Xén nợ, Nhắc nợ VietQR""";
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
