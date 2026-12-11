package com.splitdebt.api.service.bot;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.dto.chat.BotActionDto;
import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.dto.request.ExpenseParticipantRequest;
import com.splitdebt.api.dto.response.ExpenseResponse;
import com.splitdebt.api.entity.BotPendingAction;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupFundTransaction;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.BotActionStatus;
import com.splitdebt.api.entity.enums.BotActionType;
import com.splitdebt.api.entity.enums.GroupFundTransactionType;
import com.splitdebt.api.entity.enums.SplitType;
import com.splitdebt.api.exception.GroupPermissionException;
import com.splitdebt.api.repository.BotPendingActionRepository;
import com.splitdebt.api.repository.GroupFundTransactionRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.ExpenseService;
import com.splitdebt.api.service.GroupAccessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Trách nhiệm file: Vòng đời các hành động bot cần xác nhận.
 *
 * propose  → lưu hành động PENDING (hết hạn sau 10 phút), trả về thẻ có nút [Xác nhận] [Hủy]
 * confirm  → chỉ người yêu cầu được bấm; thực hiện thật (tạo khoản chi / ghi quỹ) trong 1 transaction
 * cancel   → bỏ đề xuất
 * undo     → hoàn tác việc đã làm trong vòng 10 phút sau khi xác nhận
 *
 * Mỗi hành động lưu lại tin nhắn nguồn, tin nhắn thẻ và bản ghi kết quả (resultRefType/resultRefId),
 * nên luôn tra được bản ghi nào do bot tạo ra từ tin nhắn nào.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BotActionService {

    public static final Duration CONFIRM_TTL = Duration.ofMinutes(10);
    public static final Duration UNDO_WINDOW = Duration.ofMinutes(10);

    public static final String REF_EXPENSE = "EXPENSE";
    public static final String REF_FUND_TX = "FUND_TRANSACTION";

    private final BotPendingActionRepository actionRepository;
    private final GroupRepository groupRepository;
    private final UserRepository userRepository;
    private final GroupFundTransactionRepository fundRepository;
    private final ExpenseService expenseService;
    private final GroupAccessService groupAccessService;
    private final BotMessenger messenger;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    /** Có thể thay trong test để giả lập thời gian trôi qua. */
    private Clock clock = Clock.systemDefaultZone();

    void setClock(Clock clock) {
        this.clock = clock;
    }

    // ---------------------------------------------------------------- payloads

    /** Dữ liệu để tạo khoản chi chia đều. */
    public record ExpensePayload(BigDecimal amount, String title, Long payerId, List<Long> participantIds) {}

    /** Dữ liệu để ghi góp quỹ / chi quỹ. */
    public record FundPayload(BigDecimal amount, String note) {}

    // ---------------------------------------------------------------- propose

    /**
     * Tạo đề xuất chờ xác nhận. Gọi từ bên trong transaction của lệnh.
     * Trả về thẻ CONFIRM đã gắn actionId; GroupChatBotService sẽ gửi thẻ rồi gọi attachMessage.
     */
    public BotReply propose(BotContext ctx, BotActionType type, Object payload, String title, List<String> lines) {
        BotPendingAction action = actionRepository.save(BotPendingAction.builder()
                .group(ctx.group())
                .requester(ctx.sender())
                .sourceMessageId(ctx.sourceMessageId())
                .actionType(type)
                .payload(toJson(payload))
                .status(BotActionStatus.PENDING)
                .expiresAt(now().plus(CONFIRM_TTL))
                .build());
        List<String> all = new ArrayList<>(lines);
        all.add("Chỉ " + ctx.sender().getFullName() + " bấm được Xác nhận. Đề xuất hết hạn sau "
                + CONFIRM_TTL.toMinutes() + " phút.");
        return BotReply.quiet(BotCard.info(title, all).withAction(action.getId()));
    }

    public void attachMessage(Long actionId, Long messageId) {
        actionRepository.findById(actionId).ifPresent(a -> {
            a.setMessageId(messageId);
            actionRepository.save(a);
        });
    }

    // ---------------------------------------------------------------- confirm

    public BotActionDto confirm(Long groupId, Long actionId, Long userId) {
        groupAccessService.requireActiveMember(groupId, userId);
        BotPendingAction done;
        try {
            done = transactionTemplate.execute(status -> {
                BotPendingAction a = lockOwnAction(groupId, actionId, userId);
                if (a.getStatus() != BotActionStatus.PENDING) {
                    throw new IllegalArgumentException("Đề xuất này đã được xử lý trước đó (" + statusLabel(a.getStatus()) + ").");
                }
                if (now().isAfter(a.getExpiresAt())) {
                    a.setStatus(BotActionStatus.EXPIRED);
                    a.setResolvedAt(now());
                    actionRepository.save(a);
                    return a;
                }
                execute(a);
                a.setStatus(BotActionStatus.CONFIRMED);
                a.setResolvedAt(now());
                return actionRepository.save(a);
            });
        } catch (IllegalArgumentException | GroupPermissionException ex) {
            if (ex instanceof IllegalArgumentException && !isAlreadyHandled(ex)) {
                markFailed(actionId, ex.getMessage());
            }
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("Bot action {} failed: {}", actionId, ex.getMessage());
            markFailed(actionId, ex.getMessage());
            throw new IllegalArgumentException("Không thực hiện được: " + safeMessage(ex));
        }

        if (done.getStatus() == BotActionStatus.EXPIRED) {
            throw new IllegalArgumentException("Đề xuất đã hết hạn. Bạn gõ lại lệnh nhé.");
        }
        postResultCard(done);
        return toDto(done);
    }

    private void execute(BotPendingAction a) {
        Long groupId = a.getGroup().getId();
        switch (a.getActionType()) {
            case CREATE_EXPENSE -> {
                ExpensePayload p = fromJson(a.getPayload(), ExpensePayload.class);
                CreateExpenseRequest req = new CreateExpenseRequest();
                req.setGroupId(groupId);
                req.setPayerId(p.payerId());
                req.setTitle(p.title());
                req.setDescription("Tạo qua SplitDebt Bot (tin nhắn #" + a.getSourceMessageId() + ")");
                req.setTotalAmount(p.amount());
                req.setExpenseDate(LocalDate.now(clock));
                req.setSplitType(SplitType.EQUAL);
                req.setParticipants(p.participantIds().stream().map(id -> {
                    ExpenseParticipantRequest pr = new ExpenseParticipantRequest();
                    pr.setUserId(id);
                    return pr;
                }).toList());
                ExpenseResponse created = expenseService.createExpense(req, a.getRequester().getId());
                a.setResultRefType(REF_EXPENSE);
                a.setResultRefId(created.getId());
            }
            case FUND_CONTRIBUTION, FUND_SPEND -> {
                FundPayload p = fromJson(a.getPayload(), FundPayload.class);
                boolean spend = a.getActionType() == BotActionType.FUND_SPEND;
                if (spend && fundBalance(groupId).compareTo(p.amount()) < 0) {
                    throw new IllegalArgumentException("Quỹ nhóm chỉ còn " + BotText.vnd(fundBalance(groupId))
                            + ", không đủ để chi " + BotText.vnd(p.amount()) + ".");
                }
                Group group = groupRepository.findById(groupId).orElseThrow();
                User requester = userRepository.findById(a.getRequester().getId()).orElseThrow();
                GroupFundTransaction tx = fundRepository.save(GroupFundTransaction.builder()
                        .group(group)
                        .user(spend ? null : requester)
                        .createdBy(requester)
                        .type(spend ? GroupFundTransactionType.EXPENSE_PAYOUT : GroupFundTransactionType.CONTRIBUTION)
                        .amount(p.amount())
                        .note(p.note())
                        .build());
                a.setResultRefType(REF_FUND_TX);
                a.setResultRefId(tx.getId());
            }
        }
    }

    // ---------------------------------------------------------------- cancel

    public BotActionDto cancel(Long groupId, Long actionId, Long userId) {
        groupAccessService.requireActiveMember(groupId, userId);
        BotPendingAction a = transactionTemplate.execute(status -> {
            BotPendingAction x = lockOwnAction(groupId, actionId, userId);
            if (x.getStatus() != BotActionStatus.PENDING) {
                throw new IllegalArgumentException("Đề xuất này đã được xử lý trước đó (" + statusLabel(x.getStatus()) + ").");
            }
            x.setStatus(BotActionStatus.CANCELLED);
            x.setResolvedAt(now());
            return actionRepository.save(x);
        });
        return toDto(a);
    }

    // ---------------------------------------------------------------- undo

    public BotActionDto undo(Long groupId, Long actionId, Long userId) {
        groupAccessService.requireActiveMember(groupId, userId);
        BotPendingAction a;
        try {
            a = transactionTemplate.execute(status -> {
                BotPendingAction x = lockOwnAction(groupId, actionId, userId);
                undoLocked(x);
                return x;
            });
        } catch (IllegalArgumentException | GroupPermissionException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Không hoàn tác được: " + safeMessage(ex));
        }
        postUndoCard(a);
        return toDto(a);
    }

    /** Dùng cho lệnh /huy: hoàn tác việc gần nhất người này đã xác nhận qua bot. Gọi trong transaction của lệnh. */
    public BotPendingAction undoLatestFor(Long groupId, Long userId) {
        BotPendingAction latest = actionRepository
                .findFirstByGroupIdAndRequesterIdAndStatusOrderByResolvedAtDesc(groupId, userId, BotActionStatus.CONFIRMED)
                .orElseThrow(() -> new IllegalArgumentException("Bạn chưa có việc nào làm qua bot để hoàn tác."));
        BotPendingAction locked = actionRepository.findForUpdate(latest.getId()).orElseThrow();
        undoLocked(locked);
        return locked;
    }

    private void undoLocked(BotPendingAction x) {
        if (x.getStatus() != BotActionStatus.CONFIRMED) {
            throw new IllegalArgumentException("Chỉ hoàn tác được việc đã xác nhận (hiện tại: " + statusLabel(x.getStatus()) + ").");
        }
        if (x.getResolvedAt() == null || now().isAfter(x.getResolvedAt().plus(UNDO_WINDOW))) {
            throw new IllegalArgumentException("Đã quá " + UNDO_WINDOW.toMinutes()
                    + " phút nên không hoàn tác qua bot được. Bạn sửa/xoá trực tiếp trong app nhé.");
        }
        if (REF_EXPENSE.equals(x.getResultRefType())) {
            expenseService.deleteExpense(x.getResultRefId(), x.getRequester().getId());
        } else if (REF_FUND_TX.equals(x.getResultRefType())) {
            fundRepository.deleteById(x.getResultRefId());
        }
        x.setStatus(BotActionStatus.UNDONE);
        x.setResolvedAt(now());
        actionRepository.save(x);
    }

    // ---------------------------------------------------------------- read

    /** Trạng thái hành động của các thẻ, theo id tin nhắn thẻ. */
    public Map<Long, BotActionDto> findForMessages(Collection<Long> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return Map.of();
        Map<Long, BotActionDto> map = new HashMap<>();
        for (BotPendingAction a : actionRepository.findByMessageIdIn(messageIds)) {
            map.put(a.getMessageId(), toDto(a));
        }
        return map;
    }

    public BotActionDto toDto(BotPendingAction a) {
        BotActionStatus status = a.getStatus();
        if (status == BotActionStatus.PENDING && now().isAfter(a.getExpiresAt())) {
            status = BotActionStatus.EXPIRED;
        }
        LocalDateTime undoableUntil = status == BotActionStatus.CONFIRMED && a.getResolvedAt() != null
                ? a.getResolvedAt().plus(UNDO_WINDOW)
                : null;
        return new BotActionDto(
                a.getId(),
                a.getActionType().name(),
                status.name(),
                a.getRequester() != null ? a.getRequester().getId() : null,
                a.getExpiresAt(),
                undoableUntil,
                a.getErrorMessage()
        );
    }

    public BigDecimal fundBalance(Long groupId) {
        BigDecimal balance = BigDecimal.ZERO;
        for (GroupFundTransaction tx : fundRepository.findByGroupIdOrderByCreatedAtDesc(groupId)) {
            BigDecimal amt = tx.getAmount() != null ? tx.getAmount() : BigDecimal.ZERO;
            switch (tx.getType()) {
                case CONTRIBUTION -> balance = balance.add(amt);
                case EXPENSE_PAYOUT, REFUND -> balance = balance.subtract(amt);
            }
        }
        return balance;
    }

    // ---------------------------------------------------------------- helpers

    private BotPendingAction lockOwnAction(Long groupId, Long actionId, Long userId) {
        BotPendingAction a = actionRepository.findForUpdate(actionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đề xuất của bot."));
        if (!a.getGroup().getId().equals(groupId)) {
            throw new IllegalArgumentException("Không tìm thấy đề xuất của bot.");
        }
        if (!a.getRequester().getId().equals(userId)) {
            throw new GroupPermissionException("Chỉ người gõ lệnh mới xác nhận, huỷ hoặc hoàn tác được.");
        }
        return a;
    }

    private void markFailed(Long actionId, String message) {
        try {
            transactionTemplate.executeWithoutResult(status -> actionRepository.findById(actionId).ifPresent(a -> {
                if (a.getStatus() == BotActionStatus.PENDING) {
                    a.setStatus(BotActionStatus.FAILED);
                    a.setResolvedAt(now());
                    a.setErrorMessage(truncate(message, 500));
                    actionRepository.save(a);
                }
            }));
        } catch (RuntimeException ignored) {
            // không để lỗi ghi trạng thái che mất lỗi gốc
        }
    }

    private boolean isAlreadyHandled(RuntimeException ex) {
        String m = ex.getMessage();
        return m != null && (m.startsWith("Đề xuất này đã được xử lý") || m.startsWith("Không tìm thấy đề xuất"));
    }

    private void postResultCard(BotPendingAction a) {
        try {
            Group group = groupRepository.findById(a.getGroup().getId()).orElseThrow();
            String who = a.getRequester().getFullName();
            BotCard card = switch (a.getActionType()) {
                case CREATE_EXPENSE -> {
                    ExpensePayload p = fromJson(a.getPayload(), ExpensePayload.class);
                    boolean treat = p.participantIds().size() == 1 && p.participantIds().contains(p.payerId());
                    yield BotCard.result("Đã tạo khoản chi \"" + p.title() + "\"", List.of(
                            "• Tổng tiền: " + BotText.vnd(p.amount()) + " (" + who + " trả)",
                            treat ? "• " + (Objects.equals(p.payerId(), a.getRequester().getId()) ? who : "Người trả")
                                    + " bao cả nhóm · Không ai phải trả lại"
                                  : "• Chia đều " + p.participantIds().size() + " người",
                            "Gõ /huy trong " + UNDO_WINDOW.toMinutes() + " phút nếu tạo nhầm."));
                }
                case FUND_CONTRIBUTION -> {
                    FundPayload p = fromJson(a.getPayload(), FundPayload.class);
                    yield BotCard.result(who + " đã góp " + BotText.vnd(p.amount()) + " vào quỹ", List.of(
                            "• Ghi chú: " + p.note(),
                            "• Số dư quỹ: " + BotText.vnd(fundBalance(group.getId()))));
                }
                case FUND_SPEND -> {
                    FundPayload p = fromJson(a.getPayload(), FundPayload.class);
                    yield BotCard.result("Đã chi " + BotText.vnd(p.amount()) + " từ quỹ nhóm", List.of(
                            "• Nội dung: " + p.note(),
                            "• Người ghi: " + who,
                            "• Số dư quỹ: " + BotText.vnd(fundBalance(group.getId()))));
                }
            };
            messenger.postCard(group, card, true);
        } catch (RuntimeException ex) {
            log.warn("Bot result card warning: {}", ex.getMessage());
        }
    }

    private void postUndoCard(BotPendingAction a) {
        try {
            Group group = groupRepository.findById(a.getGroup().getId()).orElseThrow();
            messenger.postCard(group, BotCard.result(a.getRequester().getFullName() + " đã hoàn tác",
                    List.of("• " + describe(a))), true);
        } catch (RuntimeException ex) {
            log.warn("Bot undo card warning: {}", ex.getMessage());
        }
    }

    public String describe(BotPendingAction a) {
        return switch (a.getActionType()) {
            case CREATE_EXPENSE -> {
                ExpensePayload p = fromJson(a.getPayload(), ExpensePayload.class);
                yield "Khoản chi \"" + p.title() + "\" " + BotText.vnd(p.amount());
            }
            case FUND_CONTRIBUTION -> "Góp quỹ " + BotText.vnd(fromJson(a.getPayload(), FundPayload.class).amount());
            case FUND_SPEND -> "Chi quỹ " + BotText.vnd(fromJson(a.getPayload(), FundPayload.class).amount());
        };
    }

    private static String statusLabel(BotActionStatus s) {
        return switch (s) {
            case PENDING -> "đang chờ";
            case CONFIRMED -> "đã xác nhận";
            case CANCELLED -> "đã huỷ";
            case EXPIRED -> "đã hết hạn";
            case FAILED -> "bị lỗi";
            case UNDONE -> "đã hoàn tác";
        };
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    private String toJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> T fromJson(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String safeMessage(Throwable ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String m = ex.getMessage() != null ? ex.getMessage() : root.getClass().getSimpleName();
        return truncate(m, 200);
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
