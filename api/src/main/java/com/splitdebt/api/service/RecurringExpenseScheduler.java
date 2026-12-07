/**
 * Trách nhiệm file: Lịch tự động sinh khoản chi định kỳ hàng tháng (@Scheduled) và gửi thông báo đẩy + tin nhắn bot cho cả nhóm.
 */

package com.splitdebt.api.service;

import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.dto.request.ExpenseParticipantRequest;
import com.splitdebt.api.dto.response.ExpenseResponse;
import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.GroupMessage;
import com.splitdebt.api.entity.RecurringExpense;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.SplitType;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupMessageRepository;
import com.splitdebt.api.repository.RecurringExpenseRepository;
import com.splitdebt.api.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class RecurringExpenseScheduler {

    private final RecurringExpenseRepository recurringExpenseRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final ExpenseService expenseService;
    private final NotificationService notificationService;
    private final GroupMessageRepository groupMessageRepository;
    private final GroupChatPushService groupChatPushService;
    private final UserRepository userRepository;

    @Scheduled(cron = "0 0 8 * * *", zone = "Asia/Ho_Chi_Minh")
    @Transactional
    public void scheduledRun() {
        int count = runDueRecurringExpenses(LocalDate.now());
        if (count > 0) {
            log.info("Đã tự động tạo {} khoản chi định kỳ", count);
        }
    }

    @Transactional
    public int runDueRecurringExpenses(LocalDate today) {
        List<RecurringExpense> dueList = recurringExpenseRepository.findByActiveTrueAndNextRunDateLessThanEqual(today);
        int createdCount = 0;

        for (RecurringExpense rec : dueList) {
            try {
                Long groupId = rec.getGroup().getId();
                List<GroupMember> activeMembers = groupMemberRepository.findByGroupIdAndStatus(
                        groupId, GroupMemberStatus.ACTIVE);
                if (activeMembers.isEmpty()) {
                    continue;
                }

                CreateExpenseRequest req = new CreateExpenseRequest();
                req.setGroupId(groupId);
                req.setPayerId(rec.getPayer().getId());
                req.setTitle(rec.getTitle() + " (Định kỳ)");
                req.setDescription("Khoản chi định kỳ tự động tạo ngày " + today);
                req.setTotalAmount(rec.getAmount());
                req.setExpenseDate(today);
                req.setSplitType(SplitType.EQUAL);
                req.setParticipants(activeMembers.stream().map(m -> {
                    ExpenseParticipantRequest pr = new ExpenseParticipantRequest();
                    pr.setUserId(m.getUser().getId());
                    return pr;
                }).toList());

                ExpenseResponse created = expenseService.createExpense(req, rec.getPayer().getId());

                LocalDate next = rec.getNextRunDate();
                while (!next.isAfter(today)) {
                    next = next.plusMonths(1);
                }
                rec.setNextRunDate(next);
                recurringExpenseRepository.save(rec);

                NumberFormat nf = NumberFormat.getNumberInstance(Locale.US);
                nf.setMaximumFractionDigits(0);
                String amtStr = nf.format(rec.getAmount().setScale(0, RoundingMode.HALF_UP)) + " đ";

                for (GroupMember m : activeMembers) {
                    User u = m.getUser();
                    if (u != null && !Boolean.TRUE.equals(u.getGuest())) {
                        notificationService.createAndPush(
                                u,
                                "Khoản chi định kỳ mới: " + rec.getTitle(),
                                "Hệ thống vừa tự động tạo khoản " + rec.getTitle() + " (" + amtStr + ") cho nhóm \""
                                        + rec.getGroup().getName() + "\".",
                                "RECURRING_EXPENSE_CREATED",
                                Map.of(
                                        "groupId", String.valueOf(groupId),
                                        "expenseId", String.valueOf(created.getId())
                                )
                        );
                    }
                }

                User botUser = userRepository.findByEmail(GroupChatBotService.BOT_EMAIL)
                        .orElse(rec.getPayer());
                GroupMessage botMsg = groupMessageRepository.save(GroupMessage.builder()
                        .group(rec.getGroup())
                        .sender(botUser)
                        .content("🤖 [SplitDebt Bot] Đã tự động ghi nhận khoản chi định kỳ \""
                                + rec.getTitle() + "\" (" + amtStr + "), chia đều cho " + activeMembers.size() + " thành viên.")
                        .clientMessageId(UUID.randomUUID().toString())
                        .build());
                groupChatPushService.notifyNewMessage(botMsg);

                createdCount++;
            } catch (Exception ex) {
                log.warn("Lỗi tạo khoản chi định kỳ id={}: {}", rec.getId(), ex.getMessage());
            }
        }
        return createdCount;
    }
}

