package com.splitdebt.api.service.bot;

import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.User;

/**
 * Thông tin của một lần gọi lệnh bot.
 *
 * @param group           nhóm nơi lệnh được gõ
 * @param sender          người gõ lệnh
 * @param sourceMessageId id tin nhắn chứa lệnh
 * @param natural         true nếu người dùng gõ câu tự nhiên "@bot ..." thay vì lệnh "/..."
 */
public record BotContext(Group group, User sender, Long sourceMessageId, boolean natural) {
    public Long groupId() {
        return group.getId();
    }
}
