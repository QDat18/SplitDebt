package com.splitdebt.api.service;

import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.GroupOrderItem;
import com.splitdebt.api.entity.GroupOrderSession;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.GroupOrderStatus;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupOrderItemRepository;
import com.splitdebt.api.repository.GroupOrderSessionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class GroupOrderScheduler {

    private final GroupOrderSessionRepository sessionRepository;
    private final GroupOrderItemRepository itemRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupChatBotService groupChatBotService;
    private final NotificationService notificationService;

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void tick() {
        processDeadlines(LocalDateTime.now());
    }

    @Transactional
    public int processDeadlines(LocalDateTime now) {
        List<GroupOrderSession> openSessions = sessionRepository.findByStatus(GroupOrderStatus.OPEN);
        int actions = 0;

        for (GroupOrderSession session : openSessions) {
            LocalDateTime deadline = session.getDeadline();
            if (deadline == null) {
                continue;
            }
            Long groupId = session.getGroup().getId();

            if (!deadline.isAfter(now)) {
                session.setStatus(GroupOrderStatus.LOCKED);
                sessionRepository.save(session);
                groupChatBotService.postBotNotice(
                        session.getGroup(),
                        "🔒 Hết giờ gom đơn " + session.getStoreName() + "!\n"
                                + "• Giỏ hàng đã được tự động khóa.\n"
                                + "• Chủ đơn (" + session.getCreator().getFullName()
                                + ") có thể kiểm tra và bấm Chốt & Tạo khoản chi."
                );
                actions++;
                continue;
            }

            if (!session.isDeadlineWarningSent() && !deadline.minusMinutes(5).isAfter(now)) {
                session.setDeadlineWarningSent(true);
                sessionRepository.save(session);

                Set<Long> orderedUserIds = itemRepository.findBySessionIdOrderByCreatedAtAsc(session.getId())
                        .stream()
                        .map(i -> i.getUser().getId())
                        .collect(Collectors.toSet());

                List<User> missingUsers = groupMemberRepository
                        .findByGroupIdAndStatus(groupId, GroupMemberStatus.ACTIVE)
                        .stream()
                        .map(GroupMember::getUser)
                        .filter(Objects::nonNull)
                        .filter(u -> !Boolean.TRUE.equals(u.getGuest()))
                        .filter(u -> !orderedUserIds.contains(u.getId()))
                        .toList();

                if (!missingUsers.isEmpty()) {
                    String tags = missingUsers.stream()
                            .map(u -> "@" + u.getFullName().split("\\s+")[0])
                            .collect(Collectors.joining(" "));
                    groupChatBotService.postBotNotice(
                            session.getGroup(),
                            "⏰ Còn chưa đầy 5 phút chốt đơn " + session.getStoreName() + "!\n"
                                    + "• Chưa thấy chọn món: " + tags + "\n"
                                    + "Gõ nhanh /dat <giá> <tên món> ngay tại đây nhé!"
                    );
                    for (User u : missingUsers) {
                        notificationService.createAndPush(
                                u,
                                "⏰ Sắp chốt đơn " + session.getStoreName(),
                                "Còn dưới 5 phút là khóa giỏ hàng " + session.getStoreName() + ", vào chọn món ngay!",
                                "GROUP_ORDER_OPENED",
                                Map.of(
                                        "groupId", String.valueOf(groupId),
                                        "orderId", String.valueOf(session.getId())
                                )
                        );
                    }
                } else {
                    groupChatBotService.postBotNotice(
                            session.getGroup(),
                            "⏰ Còn chưa đầy 5 phút chốt đơn " + session.getStoreName() + " — Cả nhóm đã chọn món đủ!"
                    );
                }
                actions++;
            }
        }
        return actions;
    }
}

