package com.splitdebt.api.service.bot;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupMessage;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.MessageType;
import com.splitdebt.api.repository.GroupMessageRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.GroupChatPushService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Trách nhiệm file: Gửi tin nhắn của bot vào chat nhóm (thẻ hoặc chữ) và quyết định có gửi push hay không.
 * Tách riêng khỏi GroupChatBotService để các service khác dùng được mà không bị phụ thuộc vòng.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BotMessenger {

    public static final String BOT_EMAIL = "bot@splitdebt.local";

    private final UserRepository userRepository;
    private final GroupMessageRepository groupMessageRepository;
    private final GroupChatPushService groupChatPushService;
    private final ObjectMapper objectMapper;

    public User botUser() {
        return userRepository.findByEmail(BOT_EMAIL)
                .orElseGet(() -> userRepository.save(User.builder()
                        .fullName("SplitDebt Bot")
                        .email(BOT_EMAIL)
                        .passwordHash("BOT_NO_LOGIN")
                        .guest(false)
                        .build()));
    }

    /**
     * Gửi một thẻ bot.
     *
     * @param pushToGroup true nếu cả nhóm cần nhận thông báo đẩy (chỉ dùng cho việc làm thay đổi dữ liệu
     *                    hoặc thông báo quan trọng). Câu trả lời tra cứu như /sodu không push.
     */
    public GroupMessage postCard(Group group, BotCard card, boolean pushToGroup) {
        GroupMessage msg = groupMessageRepository.save(GroupMessage.builder()
                .group(group)
                .sender(botUser())
                .content(card.toText())
                .type(MessageType.BOT_CARD)
                .payload(toJson(card))
                .clientMessageId(UUID.randomUUID().toString())
                .build());
        if (pushToGroup) {
            try {
                groupChatPushService.notifyNewMessage(msg);
            } catch (Exception ex) {
                log.warn("Bot push warning: {}", ex.getMessage());
            }
        }
        return msg;
    }

    /** Tin nhắn chữ đơn giản của bot (dùng cho các thông báo tự động cũ). */
    public GroupMessage postText(Group group, String content, boolean pushToGroup) {
        GroupMessage msg = groupMessageRepository.save(GroupMessage.builder()
                .group(group)
                .sender(botUser())
                .content(content.trim())
                .type(MessageType.TEXT)
                .clientMessageId(UUID.randomUUID().toString())
                .build());
        if (pushToGroup) {
            try {
                groupChatPushService.notifyNewMessage(msg);
            } catch (Exception ex) {
                log.warn("Bot push warning: {}", ex.getMessage());
            }
        }
        return msg;
    }

    private String toJson(BotCard card) {
        try {
            return objectMapper.writeValueAsString(card);
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}
