/**
 * Trách nhiệm file: Điểm vào của SplitDebt Bot trong chat nhóm.
 *
 * Luồng xử lý một tin nhắn:
 *  1. Chỉ xử lý tin bắt đầu bằng "/" hoặc "@bot", bỏ qua tin của chính bot.
 *  2. Tìm lệnh: "/..." so khớp đúng tên lệnh; "@bot ..." cho từng lệnh tự nhận câu tự nhiên (BotCommandRegistry).
 *  3. Chạy lệnh trong một transaction RIÊNG. Lệnh lỗi → rollback phần của lệnh, bot trả lời thẻ lỗi.
 *     Lỗi của bot không bao giờ làm hỏng việc gửi tin nhắn của người dùng.
 *  4. Gửi thẻ trả lời. Chỉ push cho cả nhóm khi lệnh thay đổi dữ liệu (BotReply.pushToGroup).
 *
 * Mỗi lệnh nằm trong một class riêng ở package service.bot.command.
 */
package com.splitdebt.api.service;

import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupMessage;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.exception.GroupPermissionException;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.bot.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

@Slf4j
@Service
public class GroupChatBotService {

    public static final String BOT_EMAIL = BotMessenger.BOT_EMAIL;

    private static final Pattern COMPLEX_NATURAL_HINT = Pattern.compile(
            "(?i)(?:trả|với|nhưng|không tính|khong tinh|trừ|chia cả)"
    );

    private final BotCommandRegistry registry;
    private final BotMessenger messenger;
    private final BotActionService actionService;
    private final GroupRepository groupRepository;
    private final UserRepository userRepository;
    private final TransactionTemplate transactionTemplate;
    private final BotIntentParser botIntentParser;

    @Autowired
    public GroupChatBotService(
            BotCommandRegistry registry,
            BotMessenger messenger,
            BotActionService actionService,
            GroupRepository groupRepository,
            UserRepository userRepository,
            TransactionTemplate transactionTemplate,
            BotIntentParser botIntentParser
    ) {
        this.registry = registry;
        this.messenger = messenger;
        this.actionService = actionService;
        this.groupRepository = groupRepository;
        this.userRepository = userRepository;
        this.transactionTemplate = transactionTemplate;
        this.botIntentParser = botIntentParser;
    }

    public GroupChatBotService(
            BotCommandRegistry registry,
            BotMessenger messenger,
            BotActionService actionService,
            GroupRepository groupRepository,
            UserRepository userRepository,
            TransactionTemplate transactionTemplate
    ) {
        this(registry, messenger, actionService, groupRepository, userRepository, transactionTemplate, null);
    }

    /** Gọi sau khi tin nhắn của người dùng đã được lưu. Không bao giờ ném exception ra ngoài. */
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

        Group group;
        try {
            group = groupRepository.findById(incoming.getGroup().getId()).orElse(null);
        } catch (RuntimeException ex) {
            log.warn("Bot cannot load group: {}", ex.getMessage());
            return;
        }
        if (group == null) return;

        BotReply reply = runCommand(group, incoming, text, lower);
        if (reply == null) return;

        try {
            GroupMessage posted = messenger.postCard(group, reply.card(), reply.pushToGroup());
            if (reply.card().actionId() != null) {
                actionService.attachMessage(reply.card().actionId(), posted.getId());
            }
        } catch (RuntimeException ex) {
            log.warn("Bot reply post warning: {}", ex.getMessage());
        }
    }

    private BotReply runCommand(Group group, GroupMessage incoming, String text, String lower) {
        try {
            return transactionTemplate.execute(status -> {
                User sender = incoming.getSender() != null
                        ? userRepository.findById(incoming.getSender().getId()).orElse(null)
                        : null;
                if (sender == null) {
                    return BotReply.quiet(BotCard.error("Không xác định được người gửi", List.of()));
                }
                boolean natural = lower.startsWith("@bot");
                BotContext ctx = new BotContext(group, sender, incoming.getId(), natural);

                BotCommandRegistry.Resolved resolved;
                if (natural) {
                    String body = text.substring(4).trim();
                    if (body.isEmpty()) {
                        return BotReply.quiet(registry.unsupportedNaturalCard());
                    }
                    resolved = registry.resolveNatural(body, ctx);
                    boolean isComplex = COMPLEX_NATURAL_HINT.matcher(body).find();
                    if ((resolved.command() == null || isComplex) && botIntentParser != null) {
                        Optional<BotReply> aiReply = botIntentParser.tryResolve(ctx, body);
                        if (aiReply.isPresent()) {
                            return aiReply.get();
                        }
                    }
                    if (resolved.command() == null) {
                        return BotReply.quiet(registry.unsupportedNaturalCard());
                    }
                } else {
                    resolved = registry.resolveSlash(text);
                }
                if (resolved.command() == null) {
                    return BotReply.quiet(registry.helpCard());
                }
                return resolved.command().handle(ctx, resolved.args());
            });
        } catch (IllegalArgumentException | GroupPermissionException ex) {
            return BotReply.quiet(BotCard.error("Mình chưa làm được", List.of(ex.getMessage() != null ? ex.getMessage() : "Lỗi không rõ")));
        } catch (RuntimeException ex) {
            // Ghi đủ lệnh + nhóm + stacktrace để tra lỗi trên log Render; chat chỉ hiện câu chung.
            String commandName = text.isBlank() ? "" : text.trim().split("\\s+", 2)[0];
            log.error("Bot command failed: command={} groupId={} messageId={} error={}",
                    commandName, group.getId(), incoming.getId(), ex.getMessage(), ex);
            return BotReply.quiet(BotCard.error("Mình gặp lỗi khi xử lý lệnh", List.of(
                    "Bạn thử lại sau, hoặc làm trực tiếp trong app nhé.")));
        }
    }

    /** Thông báo tự động của hệ thống (đặt đơn, bảng tin...). Luôn push cho cả nhóm như trước. */
    public void postBotNotice(Group group, String content) {
        if (group == null || content == null || content.isBlank()) {
            return;
        }
        try {
            messenger.postText(group, content, true);
        } catch (Exception ex) {
            log.warn("Bot notice post warning: {}", ex.getMessage());
        }
    }
}
