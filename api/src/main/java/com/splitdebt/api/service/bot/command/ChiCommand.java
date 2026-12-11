package com.splitdebt.api.service.bot.command;

import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.BotActionType;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * /chi 240k Lẩu thái @Hung @Lan — đề xuất khoản chi chia đều, người gõ lệnh là người trả.
 * Không tag ai: chia đều cả nhóm. Có tag: chia cho những người được tag VÀ người gõ lệnh
 * (trừ khi thêm "-toi" / "không tính tôi").
 * Không ghi ngay: bot gửi thẻ xác nhận, người gõ bấm Xác nhận thì mới tạo khoản chi.
 */
@Component
@RequiredArgsConstructor
public class ChiCommand implements BotCommand {

    private static final Pattern MENTION_PATTERN = Pattern.compile("@([^\\s@,;.!?]+)");
    private static final Pattern EXCLUDE_ME = Pattern.compile("(?i)(?:^|\\s)(?:-toi|-tôi|khong tinh toi|không tính tôi)(?=\\s|$)");

    private final GroupMemberRepository groupMemberRepository;
    private final BotActionService actionService;

    @Override public String name() { return "/chi"; }
    @Override public String usage() { return "/chi 240k Lẩu thái @Hung @Lan"; }
    @Override public String description() { return "Tạo khoản chi chia đều (bạn trả, có tag thì chia cho bạn + người được tag)"; }
    @Override public boolean mutating() { return true; }
    @Override public int order() { return 1000; }

    /** Câu tự nhiên có số tiền → hiểu là muốn ghi khoản chi (vẫn phải xác nhận). Xét sau cùng. */
    @Override
    public boolean matchesNatural(String norm, BotContext ctx) {
        return BotAmountParser.parse(norm).amount() != null;
    }

    @Override
    public BotReply handle(BotContext ctx, String args) {
        BotAmountParser.ParsedAmount parsed = BotAmountParser.parse(args);
        if (parsed.amount() == null || parsed.amount().signum() <= 0) {
            return BotReply.quiet(BotCard.error("Mình chưa thấy số tiền hợp lệ", List.of(
                    "Ví dụ: /chi 240k Lẩu thái @Hung @Lan",
                    "Hoặc: /chi 1.5tr Tiền phòng")));
        }
        if (parsed.amount().compareTo(BotAmountParser.MAX_AMOUNT) > 0) {
            return BotReply.quiet(BotCard.error("Số tiền quá lớn", List.of(
                    "Bot chỉ nhận khoản chi tối đa " + BotText.vnd(BotAmountParser.MAX_AMOUNT) + ". Bạn kiểm tra lại nhé.")));
        }

        List<GroupMember> active = groupMemberRepository.findByGroupIdAndStatus(ctx.groupId(), GroupMemberStatus.ACTIVE);
        String rest = parsed.remainingText();
        // "mình bao cả nhóm", "tui khao": người gõ trả hết, không ai phải trả lại.
        if (BotTreatDetector.isTreat(rest)) {
            return proposeTreat(ctx, parsed.amount(), rest);
        }
        boolean excludeMe = EXCLUDE_ME.matcher(rest).find();
        rest = EXCLUDE_ME.matcher(rest).replaceAll(" ");

        List<String> tags = new ArrayList<>();
        Matcher m = MENTION_PATTERN.matcher(rest);
        while (m.find()) tags.add(m.group(1));

        LinkedHashMap<Long, User> participants = new LinkedHashMap<>();
        if (tags.isEmpty()) {
            for (GroupMember gm : active) {
                if (gm.getUser() != null) participants.put(gm.getUser().getId(), gm.getUser());
            }
        } else {
            if (!excludeMe) participants.put(ctx.sender().getId(), ctx.sender());
            List<String> notFound = new ArrayList<>();
            for (String tag : tags) {
                BotMemberMatcher.Result r = BotMemberMatcher.match(tag, ctx.sender(), active);
                if (r instanceof BotMemberMatcher.Found f) {
                    participants.put(f.user().getId(), f.user());
                } else if (r instanceof BotMemberMatcher.Ambiguous a) {
                    return BotReply.quiet(ambiguousCard(args, a));
                } else {
                    notFound.add("@" + tag);
                }
            }
            if (!notFound.isEmpty()) {
                return BotReply.quiet(BotCard.error("Mình chưa tìm thấy thành viên: " + String.join(", ", notFound), List.of(
                        "Bạn kiểm tra lại tên, hoặc bỏ @ để chia đều cả nhóm nhé.")));
            }
        }
        if (participants.isEmpty()) {
            return BotReply.quiet(BotCard.error("Không có ai để chia", List.of("Nhóm chưa có thành viên hoạt động.")));
        }
        if (participants.size() == 1 && participants.containsKey(ctx.sender().getId())) {
            // Người trả cũng là người duy nhất chịu tiền → không ai nợ ai, khoản chi vô nghĩa với sổ nợ nhóm.
            return BotReply.quiet(BotCard.error("Khoản chi này chỉ có mình bạn", List.of(
                    "Bạn vừa tag chính mình (bạn đã được tính sẵn khi tag người khác), nên không ai nợ ai.",
                    "Tag thêm người cùng chia, ví dụ: /chi 90k Trà sữa @Đạt",
                    "Hoặc bỏ @ để chia đều cả nhóm: /chi 90k Trà sữa",
                    "Chi tiêu riêng của bạn thì ghi ở mục Chi tiêu cá nhân nhé.")));
        }

        String title = cleanTitle(MENTION_PATTERN.matcher(rest).replaceAll(" "));
        if (title.isBlank()) title = "Chi tiêu nhóm";
        if (title.length() > 180) title = title.substring(0, 180);

        BigDecimal perPerson = parsed.amount().divide(BigDecimal.valueOf(participants.size()), 0, RoundingMode.DOWN);
        String names = String.join(", ", participants.values().stream().map(User::getFullName).toList());

        return actionService.propose(ctx, BotActionType.CREATE_EXPENSE,
                new BotActionService.ExpensePayload(parsed.amount(), title, ctx.sender().getId(),
                        new ArrayList<>(participants.keySet())),
                "Tạo khoản chi \"" + title + "\"?",
                List.of(
                        "• Tổng tiền: " + BotText.vnd(parsed.amount()) + " (" + ctx.sender().getFullName() + " trả)",
                        "• Chia đều " + participants.size() + " người, khoảng " + BotText.vnd(perPerson) + "/người",
                        "• Gồm: " + names
                ));
    }

    /** Khoản chi "bao cả nhóm": chỉ người trả là người tham gia nên không phát sinh nợ. */
    private BotReply proposeTreat(BotContext ctx, java.math.BigDecimal amount, String rest) {
        String title = cleanTitle(BotTreatDetector.stripTreatPhrase(MENTION_PATTERN.matcher(rest).replaceAll(" ")));
        if (title.isBlank()) title = "Chi tiêu nhóm";
        if (title.length() > 180) title = title.substring(0, 180);
        String who = ctx.sender().getFullName();
        return actionService.propose(ctx, BotActionType.CREATE_EXPENSE,
                new BotActionService.ExpensePayload(amount, title, ctx.sender().getId(),
                        List.of(ctx.sender().getId())),
                "Ghi khoản \"" + title + "\" (" + who + " bao)?",
                List.of(
                        "• Tổng tiền: " + BotText.vnd(amount) + " (" + who + " trả)",
                        "• " + who + " bao cả nhóm · Không ai phải trả lại",
                        "• Khoản chi vẫn được ghi vào sổ chi tiêu của nhóm"
                ));
    }

    /** Hỏi lại khi tag trùng nhiều người: mỗi lựa chọn là lệnh gõ lại với họ tên đầy đủ. */
    static BotCard ambiguousCard(String originalArgs, BotMemberMatcher.Ambiguous a) {
        List<BotCard.Option> options = new ArrayList<>();
        for (User u : a.candidates()) {
            String fullTag = "@" + u.getFullName().replace(" (khách)", "").replaceAll("\\s+", "");
            String replaced = originalArgs.replaceFirst("@" + Pattern.quote(a.tag()) + "(?=$|[\\s,;.!?])",
                    Matcher.quoteReplacement(fullTag));
            options.add(new BotCard.Option(u.getFullName(), "/chi " + replaced));
        }
        return BotCard.choice("\"@" + a.tag() + "\" là ai?", List.of(
                "Có " + a.candidates().size() + " người trong nhóm khớp với tên này. Bạn chọn đúng người nhé:"), options);
    }

    static String cleanTitle(String text) {
        String cleaned = text.replaceAll("\\s+", " ").trim();
        cleaned = cleaned.replaceAll("(?i)^(?:chi|chia|cho|tra|trả|mua)\\s+", "").trim();
        cleaned = cleaned.replaceAll("(?i)\\s+(?:chia|cho)$", "").trim();
        if (cleaned.isEmpty()) return "";
        return Character.toUpperCase(cleaned.charAt(0)) + cleaned.substring(1);
    }
}
