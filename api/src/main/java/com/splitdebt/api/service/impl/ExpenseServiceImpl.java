/**
 * Trách nhiệm file: Triển khai nghiệp vụ Expense Service Impl, điều phối repository, phân quyền và các quy tắc dữ liệu liên quan.
 */
package com.splitdebt.api.service.impl;

import com.splitdebt.api.dto.request.*;
import com.splitdebt.api.dto.response.*;
import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.ApprovalStatus;
import com.splitdebt.api.entity.enums.ExpenseConfirmationStatus;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.entity.enums.SplitType;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.exception.GroupPermissionException;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.service.ExpenseService;
import com.splitdebt.api.service.GroupAccessService;
import com.splitdebt.api.service.NotificationService;
import com.splitdebt.api.service.SettingService;
import com.splitdebt.api.service.alert.ExpenseCreatedEvent;
import com.splitdebt.api.util.MoneySplitCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExpenseServiceImpl implements ExpenseService {

    private final ExpenseRepository expenseRepository;
    private final ExpenseParticipantRepository expenseParticipantRepository;
    private final ExpenseItemRepository expenseItemRepository;
    private final ItemParticipantRepository itemParticipantRepository;
    private final GroupRepository groupRepository;
    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final SettlementRepository settlementRepository;
    private final SettingService settingService;
    private final GroupAccessService groupAccessService;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupMessageRepository groupMessageRepository;
    private final NotificationService notificationService;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional
    public ExpenseResponse createExpense(CreateExpenseRequest request, Long currentUserId) {
        validateRequest(request);
        groupAccessService.requireActiveMember(request.getGroupId(), currentUserId);
        requireExpenseUsersBelongToGroup(request, request.getGroupId());

        Group group = groupRepository.findById(request.getGroupId())
                .orElseThrow(() -> new IllegalArgumentException("Khong tim thay nhom voi ID: " + request.getGroupId()));
        User payer = userRepository.findById(request.getPayerId())
                .orElseThrow(() -> new IllegalArgumentException("Khong tim thay nguoi thanh toan voi ID: " + request.getPayerId()));

        Category category = null;
        if (request.getCategoryId() != null) {
            category = categoryRepository.findById(request.getCategoryId()).orElse(null);
        }

        Expense expense = Expense.builder()
                .group(group)
                .category(category)
                .payer(payer)
                .title(request.getTitle())
                .description(request.getDescription())
                .totalAmount(request.getTotalAmount())
                .expenseDate(request.getExpenseDate())
                .receiptUrl(request.getReceiptUrl())
                .shareToken(UUID.randomUUID().toString())
                .build();

        expense = expenseRepository.save(expense);

        processParticipants(expense, request);
        List<ExpenseItem> savedItems = processItems(expense, request);
        List<ExpenseParticipant> savedParticipants = initializeParticipantApprovals(expense, currentUserId);
        expense = expenseRepository.save(expense);
        // Trợ lý cảnh báo (R4): kiểm tra chi bất thường sau khi transaction commit.
        eventPublisher.publishEvent(new ExpenseCreatedEvent(expense.getId(), group.getId()));

        return mapToExpenseResponse(expense, savedParticipants, savedItems);
    }

    private List<ExpenseParticipant> processParticipants(Expense expense, CreateExpenseRequest request) {
        List<ExpenseParticipantRequest> participantRequests = request.getParticipants();
        if (participantRequests == null || participantRequests.isEmpty()) {
            throw new IllegalArgumentException("Danh sach nguoi tham gia chi tieu khong duoc de rong");
        }

        SplitType splitType = request.getSplitType();
        BigDecimal totalAmount = expense.getTotalAmount();
        List<ExpenseParticipant> participants = new ArrayList<>();
        int scale = settingService.getDecimalScaleByGroupId(expense.getGroup().getId());

        if (splitType == SplitType.EQUAL) {
            List<BigDecimal> calculatedAmounts = MoneySplitCalculator.calculateEqualSplit(totalAmount, participantRequests.size(), scale);
            for (int i = 0; i < participantRequests.size(); i++) {
                ExpenseParticipantRequest pr = participantRequests.get(i);
                User user = userRepository.findById(pr.getUserId())
                        .orElseThrow(() -> new IllegalArgumentException("Nguoi dung khong hop le: " + pr.getUserId()));

                participants.add(ExpenseParticipant.builder()
                        .expense(expense)
                        .user(user)
                        .splitType(SplitType.EQUAL)
                        .amount(calculatedAmounts.get(i))
                        .build());
            }
        } else if (splitType == SplitType.AMOUNT) {
            List<BigDecimal> specifiedAmounts = participantRequests.stream()
                    .map(ExpenseParticipantRequest::getAmount)
                    .collect(Collectors.toList());
            MoneySplitCalculator.validateAmountSplit(totalAmount, specifiedAmounts, scale);

            for (ExpenseParticipantRequest pr : participantRequests) {
                User user = userRepository.findById(pr.getUserId())
                        .orElseThrow(() -> new IllegalArgumentException("Nguoi dung khong hop le: " + pr.getUserId()));

                participants.add(ExpenseParticipant.builder()
                        .expense(expense)
                        .user(user)
                        .splitType(SplitType.AMOUNT)
                        .amount(pr.getAmount())
                        .build());
            }
        } else if (splitType == SplitType.PERCENT) {
            List<BigDecimal> percentages = participantRequests.stream()
                    .map(ExpenseParticipantRequest::getPercentage)
                    .collect(Collectors.toList());
            List<BigDecimal> calculatedAmounts = MoneySplitCalculator.calculatePercentSplit(totalAmount, percentages, scale);

            for (int i = 0; i < participantRequests.size(); i++) {
                ExpenseParticipantRequest pr = participantRequests.get(i);
                User user = userRepository.findById(pr.getUserId())
                        .orElseThrow(() -> new IllegalArgumentException("Nguoi dung khong hop le: " + pr.getUserId()));

                participants.add(ExpenseParticipant.builder()
                        .expense(expense)
                        .user(user)
                        .splitType(SplitType.PERCENT)
                        .percentage(pr.getPercentage())
                        .amount(calculatedAmounts.get(i))
                        .build());
            }
        } else if (splitType == SplitType.WEIGHT) {
            List<BigDecimal> weights = participantRequests.stream()
                    .map(ExpenseParticipantRequest::getWeight)
                    .collect(Collectors.toList());
            List<BigDecimal> calculatedAmounts = MoneySplitCalculator.calculateWeightSplit(totalAmount, weights, scale);

            for (int i = 0; i < participantRequests.size(); i++) {
                ExpenseParticipantRequest pr = participantRequests.get(i);
                User user = userRepository.findById(pr.getUserId())
                        .orElseThrow(() -> new IllegalArgumentException("Nguoi dung khong hop le: " + pr.getUserId()));

                participants.add(ExpenseParticipant.builder()
                        .expense(expense)
                        .user(user)
                        .splitType(SplitType.WEIGHT)
                        .weight(pr.getWeight())
                        .amount(calculatedAmounts.get(i))
                        .build());
            }
        } else if (splitType == SplitType.ITEM) {
            return new ArrayList<>();
        }

        return expenseParticipantRepository.saveAll(participants);
    }

    private List<ExpenseItem> processItems(Expense expense, CreateExpenseRequest request) {
        List<ExpenseItemRequest> itemRequests = request.getItems();
        boolean isItemSplit = request.getSplitType() == SplitType.ITEM;
        if (itemRequests == null || itemRequests.isEmpty()) {
            if (isItemSplit) {
                throw new IllegalArgumentException("Danh sach mon an khong duoc de rong khi chia theo ITEM");
            }
            return new ArrayList<>();
        }

        List<ExpenseItem> items = new ArrayList<>();
        Map<Long, BigDecimal> userTotalShareMap = new HashMap<>();
        int scale = settingService.getDecimalScaleByGroupId(expense.getGroup().getId());

        for (ExpenseItemRequest ir : itemRequests) {
            if (ir == null || ir.getItemName() == null || ir.getItemName().isBlank() || ir.getUnitPrice() == null) {
                continue;
            }
            BigDecimal qty = (ir.getQuantity() != null && ir.getQuantity().compareTo(BigDecimal.ZERO) > 0)
                    ? ir.getQuantity()
                    : BigDecimal.ONE;
            BigDecimal totalPrice = qty.multiply(ir.getUnitPrice()).setScale(scale, RoundingMode.HALF_UP);

            ExpenseItem item = ExpenseItem.builder()
                    .expense(expense)
                    .itemName(ir.getItemName().trim())
                    .quantity(qty)
                    .unitPrice(ir.getUnitPrice())
                    .totalPrice(totalPrice)
                    .build();

            item = expenseItemRepository.save(item);

            if (isItemSplit) {
                List<ItemParticipant> itemParticipants = new ArrayList<>();
                List<ItemParticipantRequest> ipRequests = ir.getParticipants();
                if (ipRequests != null && !ipRequests.isEmpty()) {
                    int count = ipRequests.size();
                    List<BigDecimal> equalShares = MoneySplitCalculator.calculateEqualSplit(totalPrice, count, scale);

                    for (int i = 0; i < count; i++) {
                        ItemParticipantRequest ipr = ipRequests.get(i);
                        User user = userRepository.findById(ipr.getUserId())
                                .orElseThrow(() -> new IllegalArgumentException("Nguoi dung khong hop le: " + ipr.getUserId()));

                        BigDecimal share = ipr.getShareAmount() != null ? ipr.getShareAmount() : equalShares.get(i);

                        itemParticipants.add(ItemParticipant.builder()
                                .item(item)
                                .user(user)
                                .shareAmount(share)
                                .build());

                        userTotalShareMap.put(user.getId(), userTotalShareMap.getOrDefault(user.getId(), BigDecimal.ZERO).add(share));
                    }
                    itemParticipantRepository.saveAll(itemParticipants);
                }
            }
            items.add(item);
        }

        if (isItemSplit) {
            // Save ExpenseParticipants for ITEM split
            List<ExpenseParticipant> expenseParticipants = new ArrayList<>();
            for (Long uId : userTotalShareMap.keySet()) {
                User user = userRepository.findById(uId).orElseThrow();
                expenseParticipants.add(ExpenseParticipant.builder()
                        .expense(expense)
                        .user(user)
                        .splitType(SplitType.ITEM)
                        .amount(userTotalShareMap.get(uId))
                        .build());
            }
            expenseParticipantRepository.saveAll(expenseParticipants);
        }

        return items;
    }

    @Override
    @Transactional
    public ExpenseResponse getExpenseById(Long id, Long currentUserId) {
        Expense expense = expenseRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Khong tim thay khoản chi tieu voi ID: " + id));

        groupAccessService.requireActiveMember(expense.getGroup().getId(), currentUserId);

        if (expense.getShareToken() == null || expense.getShareToken().isBlank()) {
            expense.setShareToken(UUID.randomUUID().toString());
            expense = expenseRepository.save(expense);
        }

        List<ExpenseParticipant> participants = expenseParticipantRepository.findByExpenseId(id);
        List<ExpenseItem> items = expenseItemRepository.findByExpenseId(id);

        return mapToExpenseResponse(expense, participants, items);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExpenseResponse> getExpensesByGroupId(Long groupId, Long currentUserId) {
        groupAccessService.requireActiveMember(groupId, currentUserId);
        List<Expense> expenses = expenseRepository.findByGroupIdOrderByCreatedAtDescIdDesc(groupId);
        return mapToExpenseResponseList(expenses);
    }

    /** Số khoản mỗi trang tối đa, tránh app xin quá nhiều một lần. */
    static final int MAX_PAGE_SIZE = 50;

    @Override
    @Transactional(readOnly = true)
    public com.splitdebt.api.dto.response.ExpensePageResponse getExpensePageByGroupId(
            Long groupId, Long currentUserId, int page, int size, String filter) {
        groupAccessService.requireActiveMember(groupId, currentUserId);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        org.springframework.data.domain.Pageable pageable = org.springframework.data.domain.PageRequest.of(
                safePage, safeSize,
                org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Order.desc("createdAt"),
                        org.springframework.data.domain.Sort.Order.desc("id")));
        String f = filter == null ? "ALL" : filter.trim().toUpperCase(java.util.Locale.ROOT);
        org.springframework.data.domain.Page<Expense> result = switch (f) {
            case "PENDING_ME" -> expenseRepository.findPendingForUser(
                    groupId, currentUserId, com.splitdebt.api.entity.enums.ApprovalStatus.PENDING, pageable);
            case "DISPUTED" -> expenseRepository.findByGroupIdAndConfirmationStatus(
                    groupId, com.splitdebt.api.entity.enums.ExpenseConfirmationStatus.DISPUTED, pageable);
            case "ALL" -> expenseRepository.findByGroupId(groupId, pageable);
            default -> throw new IllegalArgumentException("Bo loc khong hop le: " + filter);
        };
        List<ExpenseResponse> items = mapToExpenseResponseList(result.getContent());
        return new com.splitdebt.api.dto.response.ExpensePageResponse(
                items, safePage, safeSize, result.getTotalElements(), result.hasNext(),
                expenseRepository.sumTotalAmountByGroupId(groupId),
                expenseRepository.countByGroupId(groupId));
    }

    /** Batch-load participants & items in 2 queries instead of 2N queries per page. */
    private List<ExpenseResponse> mapToExpenseResponseList(List<Expense> expenses) {
        if (expenses.isEmpty()) {
            return List.of();
        }
        List<Long> expenseIds = expenses.stream().map(Expense::getId).toList();
        java.util.Map<Long, List<ExpenseParticipant>> participantsByExpense = expenseParticipantRepository
                .findByExpenseIdIn(expenseIds)
                .stream()
                .collect(java.util.stream.Collectors.groupingBy(p -> p.getExpense().getId()));
        java.util.Map<Long, List<ExpenseItem>> itemsByExpense = expenseItemRepository
                .findByExpenseIdIn(expenseIds)
                .stream()
                .collect(java.util.stream.Collectors.groupingBy(i -> i.getExpense().getId()));

        List<ExpenseResponse> responses = new ArrayList<>(expenses.size());
        for (Expense expense : expenses) {
            responses.add(mapToExpenseResponse(
                    expense,
                    participantsByExpense.getOrDefault(expense.getId(), List.of()),
                    itemsByExpense.getOrDefault(expense.getId(), List.of())));
        }
        return responses;
    }

    @Override
    @Transactional
    public ExpenseResponse updateExpense(Long id, CreateExpenseRequest request, Long currentUserId) {
        Expense expense = expenseRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Khong tim thay khoản chi tieu voi ID: " + id));

        requireCanManageExpense(expense, currentUserId);
        if (request.getGroupId() != null && !request.getGroupId().equals(expense.getGroup().getId())) {
            throw new IllegalArgumentException("Không thể chuyển khoản chi sang nhóm khác");
        }
        request.setGroupId(expense.getGroup().getId());
        validateRequest(request);
        requireExpenseUsersBelongToGroup(request, expense.getGroup().getId());

        // TASK BE2-EXP-02: Lock logic for settled expenses
        checkIfExpenseIsLocked(expense);

        BigDecimal oldTotal = expense.getTotalAmount();

        expense.setTitle(request.getTitle());
        expense.setDescription(request.getDescription());
        expense.setTotalAmount(request.getTotalAmount());
        expense.setExpenseDate(request.getExpenseDate());
        expense.setReceiptUrl(request.getReceiptUrl());
        expense.setEditedAt(LocalDateTime.now());
        expense.setPayer(userRepository.findById(request.getPayerId())
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy người thanh toán")));

        if (request.getCategoryId() != null) {
            Category cat = categoryRepository.findById(request.getCategoryId()).orElse(null);
            expense.setCategory(cat);
        }

        expense = expenseRepository.save(expense);

        // Delete old details and recreate
        expenseParticipantRepository.deleteByExpenseId(id);
        List<ExpenseItem> oldItems = expenseItemRepository.findByExpenseId(id);
        for (ExpenseItem item : oldItems) {
            itemParticipantRepository.deleteByItemId(item.getId());
        }
        expenseItemRepository.deleteByExpenseId(id);

        processParticipants(expense, request);
        List<ExpenseItem> savedItems = processItems(expense, request);
        List<ExpenseParticipant> savedParticipants = initializeParticipantApprovals(expense, currentUserId);
        expense = expenseRepository.save(expense);

        recordExpenseUpdatedInChat(expense, currentUserId, oldTotal);

        return mapToExpenseResponse(expense, savedParticipants, savedItems);
    }

    @Override
    @Transactional
    public ExpenseResponse confirmExpense(Long id, ConfirmExpenseRequest request, Long currentUserId) {
        if (request == null || request.getStatus() == null || request.getStatus() == ApprovalStatus.PENDING) {
            throw new IllegalArgumentException("Trạng thái xác nhận phải là APPROVED hoặc REJECTED");
        }
        String trimmedComment = request.getComment() == null ? null : request.getComment().trim();
        if (request.getStatus() == ApprovalStatus.REJECTED && (trimmedComment == null || trimmedComment.isEmpty())) {
            throw new IllegalArgumentException("Vui lòng nhập lý do không đồng ý");
        }

        Expense expense = expenseRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Khong tim thay khoản chi tieu voi ID: " + id));
        groupAccessService.requireActiveMember(expense.getGroup().getId(), currentUserId);

        List<ExpenseParticipant> participants = expenseParticipantRepository.findByExpenseId(id);
        ExpenseParticipant target = participants.stream()
                .filter(p -> p.getUser().getId().equals(currentUserId))
                .findFirst()
                .orElseThrow(() -> new GroupPermissionException("Bạn không thuộc danh sách chia tiền của khoản chi này"));

        target.setApprovalStatus(request.getStatus());
        target.setApprovalComment(trimmedComment != null && !trimmedComment.isEmpty() ? trimmedComment : null);
        target.setRespondedAt(LocalDateTime.now());
        expenseParticipantRepository.save(target);

        expense.setConfirmationStatus(computeConfirmationStatus(participants));
        expense = expenseRepository.save(expense);

        if (request.getStatus() == ApprovalStatus.REJECTED
                && !expense.getPayer().getId().equals(currentUserId)) {
            notificationService.createAndPush(
                    expense.getPayer(),
                    "Khoản chi cần xem lại",
                    target.getUser().getFullName() + " không đồng ý khoản chi \""
                    + expense.getTitle() + "\": " + trimmedComment,
                    "EXPENSE_DISPUTED",
                    Map.of(
                            "groupId", String.valueOf(expense.getGroup().getId()),
                            "expenseId", String.valueOf(expense.getId())
                    )
            );
        }

        List<ExpenseItem> items = expenseItemRepository.findByExpenseId(id);
        return mapToExpenseResponse(expense, participants, items);
    }

    private List<ExpenseParticipant> initializeParticipantApprovals(Expense expense, Long actorUserId) {
        List<ExpenseParticipant> participants = expenseParticipantRepository.findByExpenseId(expense.getId());
        LocalDateTime now = LocalDateTime.now();
        for (ExpenseParticipant p : participants) {
            boolean isActor = p.getUser().getId().equals(actorUserId);
            p.setApprovalStatus(isActor ? ApprovalStatus.APPROVED : ApprovalStatus.PENDING);
            p.setApprovalComment(null);
            p.setRespondedAt(isActor ? now : null);
        }
        expenseParticipantRepository.saveAll(participants);
        expense.setConfirmationStatus(computeConfirmationStatus(participants));
        return participants;
    }

    private ExpenseConfirmationStatus computeConfirmationStatus(List<ExpenseParticipant> participants) {
        if (participants.isEmpty()) {
            return ExpenseConfirmationStatus.PENDING_CONFIRMATION;
        }
        boolean hasRejected = participants.stream()
                .anyMatch(p -> p.getApprovalStatus() == ApprovalStatus.REJECTED);
        if (hasRejected) {
            return ExpenseConfirmationStatus.DISPUTED;
        }
        boolean allApproved = participants.stream()
                .allMatch(p -> p.getApprovalStatus() == ApprovalStatus.APPROVED);
        return allApproved
                ? ExpenseConfirmationStatus.CONFIRMED
                : ExpenseConfirmationStatus.PENDING_CONFIRMATION;
    }

    private void recordExpenseUpdatedInChat(Expense expense, Long editorUserId, BigDecimal oldTotal) {
        User editor = userRepository.findById(editorUserId).orElse(null);
        if (editor == null) {
            return;
        }
        String text = String.format(
                "[Hệ thống] %s đã chỉnh sửa khoản chi \"%s\" (%s → %sđ). Mời mọi người xác nhận lại.",
                editor.getFullName(),
                expense.getTitle(),
                oldTotal.stripTrailingZeros().toPlainString(),
                expense.getTotalAmount().stripTrailingZeros().toPlainString()
        );
        groupMessageRepository.save(GroupMessage.builder()
                .group(expense.getGroup())
                .sender(editor)
                .content(text)
                .clientMessageId(UUID.randomUUID().toString())
                .build());

        List<ExpenseParticipant> participants = expenseParticipantRepository.findByExpenseId(expense.getId());
        for (ExpenseParticipant p : participants) {
            if (!p.getUser().getId().equals(editorUserId)) {
                notificationService.createAndPush(
                        p.getUser(),
                        "Khoản chi đã được chỉnh sửa",
                        editor.getFullName() + " vừa cập nhật \"" + expense.getTitle() + "\". Vui lòng xác nhận lại.",
                        "EXPENSE_UPDATED",
                        Map.of(
                                "groupId", String.valueOf(expense.getGroup().getId()),
                                "expenseId", String.valueOf(expense.getId())
                        )
                );
            }
        }
    }

    @Override
    @Transactional
    public void deleteExpense(Long id, Long currentUserId) {
        Expense expense = expenseRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Khong tim thay khoản chi tieu voi ID: " + id));

        requireCanManageExpense(expense, currentUserId);

        // TASK BE2-EXP-02: Lock logic for settled expenses
        checkIfExpenseIsLocked(expense);

        expenseRepository.delete(expense);
    }

    private void checkIfExpenseIsLocked(Expense expense) {
        List<Settlement> confirmedSettlements = settlementRepository.findByGroupIdAndStatus(
                expense.getGroup().getId(), SettlementStatus.CONFIRMED);

        if (!confirmedSettlements.isEmpty()) {
            throw new IllegalArgumentException("Nhom nay da co giao dich quyet toan da chot (CONFIRMED). Khoan chi tieu khong thể sửa/xóa!");
        }
    }

    private void requireCanManageExpense(Expense expense, Long currentUserId) {
        GroupMember member = groupMemberRepository
                .findByGroupIdAndUserId(expense.getGroup().getId(), currentUserId)
                .filter(value -> value.getStatus() == GroupMemberStatus.ACTIVE)
                .orElseThrow(() -> new GroupPermissionException(
                        "Bạn không phải thành viên đang hoạt động của nhóm"));

        boolean isPayer = expense.getPayer().getId().equals(currentUserId);
        boolean isManager = member.getRole() == GroupRole.OWNER || member.getRole() == GroupRole.ADMIN;
        if (!isPayer && !isManager) {
            throw new GroupPermissionException(
                    "Chỉ người thanh toán, chủ nhóm hoặc quản trị viên được sửa/xóa khoản chi");
        }
    }

    private void requireExpenseUsersBelongToGroup(CreateExpenseRequest request, Long groupId) {
        Set<Long> userIds = new HashSet<>();
        userIds.add(request.getPayerId());
        request.getParticipants().forEach(participant -> userIds.add(participant.getUserId()));
        if (request.getItems() != null) {
            request.getItems().stream()
                    .filter(Objects::nonNull)
                    .filter(item -> item.getParticipants() != null)
                    .flatMap(item -> item.getParticipants().stream())
                    .forEach(participant -> userIds.add(participant.getUserId()));
        }
        userIds.forEach(userId -> groupAccessService.requireActiveMember(groupId, userId));
    }

    private void validateRequest(CreateExpenseRequest request) {
        if (request == null || request.getGroupId() == null) {
            throw new IllegalArgumentException("Nhóm không được để trống");
        }
        if (request.getPayerId() == null) {
            throw new IllegalArgumentException("Người thanh toán không được để trống");
        }
        if (request.getTitle() == null || request.getTitle().isBlank()
                || request.getTitle().trim().length() > 200) {
            throw new IllegalArgumentException("Tên khoản chi phải có từ 1 đến 200 ký tự");
        }
        request.setTitle(request.getTitle().trim());
        if (request.getTotalAmount() == null
                || request.getTotalAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Tổng số tiền chi tiêu phải lớn hơn 0");
        }
        if (request.getExpenseDate() == null) {
            throw new IllegalArgumentException("Ngày chi tiêu không được để trống");
        }
        if (request.getSplitType() == null) {
            throw new IllegalArgumentException("Kiểu chia tiền không được để trống");
        }
        if (request.getParticipants() == null || request.getParticipants().isEmpty()) {
            throw new IllegalArgumentException("Danh sách người tham gia không được để trống");
        }

        Set<Long> participantIds = new HashSet<>();
        for (ExpenseParticipantRequest participant : request.getParticipants()) {
            if (participant == null || participant.getUserId() == null) {
                throw new IllegalArgumentException("Người tham gia không hợp lệ");
            }
            if (!participantIds.add(participant.getUserId())) {
                throw new IllegalArgumentException("Danh sách người tham gia bị trùng");
            }
            switch (request.getSplitType()) {
                case AMOUNT ->
                    requirePositive(participant.getAmount(), "Số tiền chia");
                case PERCENT ->
                    requirePositive(participant.getPercentage(), "Phần trăm chia");
                case WEIGHT ->
                    requirePositive(participant.getWeight(), "Trọng số chia");
                default -> {
                }
            }
        }

        if (request.getSplitType() == SplitType.ITEM) {
            validateItems(request);
        }
    }

    private void validateItems(CreateExpenseRequest request) {
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new IllegalArgumentException("Danh sách món không được để trống khi chia theo món");
        }
        BigDecimal itemTotal = BigDecimal.ZERO;
        for (ExpenseItemRequest item : request.getItems()) {
            if (item == null || item.getItemName() == null || item.getItemName().isBlank()) {
                throw new IllegalArgumentException("Tên món không được để trống");
            }
            requirePositive(item.getQuantity(), "Số lượng món");
            requirePositive(item.getUnitPrice(), "Đơn giá món");
            if (item.getParticipants() == null || item.getParticipants().isEmpty()) {
                throw new IllegalArgumentException("Mỗi món phải có ít nhất một người tham gia");
            }
            Set<Long> itemParticipantIds = new HashSet<>();
            for (ItemParticipantRequest participant : item.getParticipants()) {
                if (participant == null || participant.getUserId() == null
                        || !itemParticipantIds.add(participant.getUserId())) {
                    throw new IllegalArgumentException("Người tham gia món không hợp lệ hoặc bị trùng");
                }
                if (participant.getShareAmount() != null) {
                    requirePositive(participant.getShareAmount(), "Phần tiền của món");
                }
            }
            itemTotal = itemTotal.add(item.getQuantity().multiply(item.getUnitPrice()));
        }
        if (itemTotal.compareTo(request.getTotalAmount()) != 0) {
            throw new IllegalArgumentException("Tổng tiền các món phải bằng tổng khoản chi");
        }
    }

    private void requirePositive(BigDecimal value, String fieldName) {
        if (value == null || value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(fieldName + " phải lớn hơn 0");
        }
    }

    private ExpenseResponse mapToExpenseResponse(Expense expense, List<ExpenseParticipant> participants, List<ExpenseItem> items) {
        List<ExpenseParticipantResponse> participantResponses = participants.stream()
                .map(p -> ExpenseParticipantResponse.builder()
                        .id(p.getId())
                        .userId(p.getUser().getId())
                        .userName(p.getUser().getFullName())
                        .userAvatar(p.getUser().getAvatarUrl())
                        .splitType(p.getSplitType())
                        .amount(p.getAmount())
                        .percentage(p.getPercentage())
                        .weight(p.getWeight())
                        .approvalStatus(p.getApprovalStatus() != null ? p.getApprovalStatus() : ApprovalStatus.PENDING)
                        .approvalComment(p.getApprovalComment())
                        .respondedAt(p.getRespondedAt())
                        .build())
                .collect(Collectors.toList());

        List<ExpenseItemResponse> itemResponses = items.stream()
                .map(item -> {
                    List<ItemParticipant> itemParts = itemParticipantRepository.findByItemId(item.getId());
                    List<ItemParticipantResponse> ipResponses = itemParts.stream()
                            .map(ip -> ItemParticipantResponse.builder()
                                    .id(ip.getId())
                                    .userId(ip.getUser().getId())
                                    .userName(ip.getUser().getFullName())
                                    .userAvatar(ip.getUser().getAvatarUrl())
                                    .shareAmount(ip.getShareAmount())
                                    .build())
                            .collect(Collectors.toList());

                    return ExpenseItemResponse.builder()
                            .id(item.getId())
                            .itemName(item.getItemName())
                            .quantity(item.getQuantity())
                            .unitPrice(item.getUnitPrice())
                            .totalPrice(item.getTotalPrice())
                            .participants(ipResponses)
                            .build();
                })
                .collect(Collectors.toList());

        return ExpenseResponse.builder()
                .id(expense.getId())
                .groupId(expense.getGroup().getId())
                .groupName(expense.getGroup().getName())
                .categoryId(expense.getCategory() != null ? expense.getCategory().getId() : null)
                .categoryName(expense.getCategory() != null ? expense.getCategory().getName() : null)
                .categoryIcon(expense.getCategory() != null ? expense.getCategory().getIcon() : null)
                .payerId(expense.getPayer().getId())
                .payerName(expense.getPayer().getFullName())
                .payerAvatar(expense.getPayer().getAvatarUrl())
                .title(expense.getTitle())
                .description(expense.getDescription())
                .totalAmount(expense.getTotalAmount())
                .expenseDate(expense.getExpenseDate())
                .receiptUrl(expense.getReceiptUrl())
                .confirmationStatus(expense.getConfirmationStatus() != null
                        ? expense.getConfirmationStatus()
                        : ExpenseConfirmationStatus.PENDING_CONFIRMATION)
                .editedAt(expense.getEditedAt())
                .shareToken(expense.getShareToken())
                .createdAt(expense.getCreatedAt())
                .updatedAt(expense.getUpdatedAt())
                .participants(participantResponses)
                .items(itemResponses)
                .build();
    }
}
