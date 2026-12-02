/**
 * Trách nhiệm file: Nghiệp vụ Phiên đặt đơn nhóm (GrabFood/ShopeeFood) và công thức chia 3 tầng tăng đồng thuận.
 */

package com.splitdebt.api.service;

import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.dto.request.ExpenseItemRequest;
import com.splitdebt.api.dto.request.ExpenseParticipantRequest;
import com.splitdebt.api.dto.request.ItemParticipantRequest;
import com.splitdebt.api.dto.response.ExpenseResponse;
import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.GroupOrderStatus;
import com.splitdebt.api.entity.enums.ShippingSplitMode;
import com.splitdebt.api.entity.enums.SplitType;
import com.splitdebt.api.exception.GroupPermissionException;
import com.splitdebt.api.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class GroupOrderService {

    private final GroupOrderSessionRepository sessionRepository;
    private final GroupOrderItemRepository itemRepository;
    private final GroupRepository groupRepository;
    private final UserRepository userRepository;
    private final GroupAccessService groupAccessService;
    private final ExpenseService expenseService;
    private final NotificationService notificationService;
    private final GroupMemberRepository groupMemberRepository;

    public record MemberBreakdown(
            Long userId,
            String fullName,
            BigDecimal itemsTotal,
            BigDecimal shippingShare,
            BigDecimal discountShare,
            BigDecimal finalAmount
    ) {}

    public record GroupOrderDto(
            Long id,
            Long groupId,
            Long creatorId,
            String creatorName,
            String storeName,
            String sourceUrl,
            ShippingSplitMode shippingSplitMode,
            BigDecimal shippingFee,
            BigDecimal freeshipDiscount,
            BigDecimal orderDiscount,
            GroupOrderStatus status,
            Long convertedExpenseId,
            LocalDateTime deadline,
            List<Map<String, Object>> items,
            List<Map<String, Object>> aggregatedItems,
            List<MemberBreakdown> breakdown
    ) {}

    @Transactional(readOnly = true)
    public List<GroupOrderDto> listGroupOrders(Long groupId, Long currentUserId) {
        groupAccessService.requireActiveMember(groupId, currentUserId);
        return sessionRepository.findByGroupIdOrderByCreatedAtDesc(groupId).stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public GroupOrderDto createSession(
            Long groupId,
            String storeName,
            String sourceUrl,
            ShippingSplitMode splitMode,
            Integer deadlineMinutes,
            Long currentUserId
    ) {
        groupAccessService.requireActiveMember(groupId, currentUserId);
        if (storeName == null || storeName.isBlank()) {
            throw new IllegalArgumentException("Tên quán không được để trống");
        }
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy nhóm"));
        User creator = userRepository.findById(currentUserId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy người dùng"));

        int mins = (deadlineMinutes != null && deadlineMinutes > 0) ? deadlineMinutes : 30;
        GroupOrderSession session = sessionRepository.save(GroupOrderSession.builder()
                .group(group)
                .creator(creator)
                .storeName(storeName.trim())
                .sourceUrl(sourceUrl != null ? sourceUrl.trim() : null)
                .shippingSplitMode(splitMode != null ? splitMode : ShippingSplitMode.PROPORTIONAL)
                .deadline(LocalDateTime.now().plusMinutes(mins))
                .build());

        for (GroupMember gm : groupMemberRepository.findByGroupId(groupId)) {
            if (!gm.getUser().getId().equals(currentUserId)) {
                notificationService.createAndPush(
                        gm.getUser(),
                        "Mời đặt đơn nhóm: " + session.getStoreName(),
                        creator.getFullName() + " vừa mở phiên đặt đơn nhóm. Vào chọn món của bạn ngay!",
                        "GROUP_ORDER_OPENED",
                        Map.of("groupId", String.valueOf(groupId), "orderId", String.valueOf(session.getId()))
                );
            }
        }
        return toDto(session);
    }

    @Transactional
    public GroupOrderDto addItem(
            Long sessionId,
            String itemName,
            Integer quantity,
            BigDecimal unitPrice,
            String note,
            Long currentUserId
    ) {
        GroupOrderSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phiên đặt đơn"));
        groupAccessService.requireActiveMember(session.getGroup().getId(), currentUserId);
        if (session.getStatus() != GroupOrderStatus.OPEN) {
            throw new IllegalArgumentException("Phiên đặt đơn đã chốt, không thể thêm món");
        }
        if (itemName == null || itemName.isBlank() || unitPrice == null || unitPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Tên món và đơn giá phải hợp lệ");
        }
        int qty = quantity != null && quantity > 0 ? quantity : 1;
        User user = userRepository.findById(currentUserId).orElseThrow();

        itemRepository.save(GroupOrderItem.builder()
                .session(session)
                .user(user)
                .itemName(itemName.trim())
                .quantity(qty)
                .unitPrice(unitPrice)
                .note(note != null ? note.trim() : null)
                .build());

        return toDto(session);
    }

    @Transactional
    public GroupOrderDto removeItem(Long sessionId, Long itemId, Long currentUserId) {
        GroupOrderSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phiên đặt đơn"));
        groupAccessService.requireActiveMember(session.getGroup().getId(), currentUserId);
        if (session.getStatus() != GroupOrderStatus.OPEN) {
            throw new IllegalArgumentException("Phiên đặt đơn đã chốt, không thể xóa món");
        }
        GroupOrderItem item = itemRepository.findById(itemId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy món"));
        if (!item.getSession().getId().equals(sessionId)) {
            throw new IllegalArgumentException("Món không thuộc phiên này");
        }
        boolean isOwner = item.getUser().getId().equals(currentUserId)
                || session.getCreator().getId().equals(currentUserId);
        if (!isOwner) {
            throw new GroupPermissionException("Chỉ người đặt món hoặc chủ đơn được xóa món này");
        }
        itemRepository.delete(item);
        return toDto(session);
    }

    @Transactional
    public GroupOrderDto setLockState(Long sessionId, boolean locked, Long currentUserId) {
        GroupOrderSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phiên đặt đơn"));
        groupAccessService.requireActiveMember(session.getGroup().getId(), currentUserId);
        if (!session.getCreator().getId().equals(currentUserId)) {
            throw new GroupPermissionException("Chỉ chủ đơn mới được khóa hoặc mở lại giỏ hàng");
        }
        if (session.getStatus() == GroupOrderStatus.CONVERTED || session.getStatus() == GroupOrderStatus.CANCELLED) {
            throw new IllegalArgumentException("Phiên đặt đơn đã kết thúc");
        }
        session.setStatus(locked ? GroupOrderStatus.LOCKED : GroupOrderStatus.OPEN);
        return toDto(sessionRepository.save(session));
    }

    @Transactional
    public ExpenseResponse convertToExpense(
            Long sessionId,
            BigDecimal shippingFee,
            BigDecimal freeshipDiscount,
            BigDecimal orderDiscount,
            ShippingSplitMode splitMode,
            Long currentUserId
    ) {
        GroupOrderSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phiên đặt đơn"));
        groupAccessService.requireActiveMember(session.getGroup().getId(), currentUserId);
        if (!session.getCreator().getId().equals(currentUserId)) {
            throw new GroupPermissionException("Chỉ chủ đơn mới được chốt phiên và tạo khoản chi");
        }
        if (session.getStatus() != GroupOrderStatus.OPEN && session.getStatus() != GroupOrderStatus.LOCKED) {
            throw new IllegalArgumentException("Phiên đặt đơn đã được chốt trước đó");
        }

        List<GroupOrderItem> items = itemRepository.findBySessionIdOrderByCreatedAtAsc(sessionId);
        if (items.isEmpty()) {
            throw new IllegalArgumentException("Phiên đặt đơn chưa có món nào");
        }

        session.setShippingFee(nonNeg(shippingFee));
        session.setFreeshipDiscount(nonNeg(freeshipDiscount));
        session.setOrderDiscount(nonNeg(orderDiscount));
        if (splitMode != null) {
            session.setShippingSplitMode(splitMode);
        }

        List<MemberBreakdown> breakdown = calculateBreakdown(items, session);
        BigDecimal grandTotal = breakdown.stream()
                .map(MemberBreakdown::finalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        CreateExpenseRequest req = new CreateExpenseRequest();
        req.setGroupId(session.getGroup().getId());
        req.setPayerId(currentUserId);
        req.setTitle("Đặt nhóm: " + session.getStoreName());
        req.setDescription(session.getSourceUrl() != null && !session.getSourceUrl().isBlank()
                ? "Đặt đơn nhóm (" + session.getSourceUrl() + ")"
                : "Đặt đơn nhóm");
        req.setTotalAmount(grandTotal);
        req.setExpenseDate(LocalDate.now());
        req.setSplitType(SplitType.AMOUNT);
        req.setParticipants(breakdown.stream().map(b -> {
            ExpenseParticipantRequest pr = new ExpenseParticipantRequest();
            pr.setUserId(b.userId());
            pr.setAmount(b.finalAmount());
            return pr;
        }).toList());

        ExpenseResponse created = expenseService.createExpense(req, currentUserId);
        session.setStatus(GroupOrderStatus.CONVERTED);
        session.setConvertedExpenseId(created.getId());
        sessionRepository.save(session);
        return created;
    }

    /**
     * Tính toán chia 3 tầng (Món 100% -> Freeship trừ vào ship -> Voucher & Ship còn lại)
     * kèm làm tròn Largest Remainder để tổng các thành viên khớp 100% tổng hóa đơn.
     */
    public List<MemberBreakdown> calculateBreakdown(List<GroupOrderItem> items, GroupOrderSession session) {
        if (items.isEmpty()) return List.of();

        Map<Long, BigDecimal> userItemsMap = new LinkedHashMap<>();
        Map<Long, String> userNames = new LinkedHashMap<>();
        for (GroupOrderItem item : items) {
            Long uid = item.getUser().getId();
            BigDecimal lineTotal = item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
            userItemsMap.merge(uid, lineTotal, BigDecimal::add);
            userNames.putIfAbsent(uid, item.getUser().getFullName());
        }

        BigDecimal itemsSum = userItemsMap.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal netShipping = nonNeg(session.getShippingFee()).subtract(nonNeg(session.getFreeshipDiscount()));
        if (netShipping.compareTo(BigDecimal.ZERO) < 0) {
            netShipping = BigDecimal.ZERO;
        }
        BigDecimal orderDiscount = nonNeg(session.getOrderDiscount());
        if (orderDiscount.compareTo(itemsSum) > 0) {
            orderDiscount = itemsSum;
        }

        List<Long> userIds = new ArrayList<>(userItemsMap.keySet());
        List<BigDecimal> shippingShares = allocateAmount(
                netShipping,
                userIds,
                userItemsMap,
                itemsSum,
                session.getShippingSplitMode() == ShippingSplitMode.EQUAL
        );
        List<BigDecimal> discountShares = allocateAmount(
                orderDiscount,
                userIds,
                userItemsMap,
                itemsSum,
                false
        );

        List<MemberBreakdown> result = new ArrayList<>();
        for (int i = 0; i < userIds.size(); i++) {
            Long uid = userIds.get(i);
            BigDecimal mTotal = userItemsMap.get(uid).setScale(0, RoundingMode.HALF_UP);
            BigDecimal ship = shippingShares.get(i);
            BigDecimal disc = discountShares.get(i);
            BigDecimal finalAmt = mTotal.add(ship).subtract(disc);
            if (finalAmt.compareTo(BigDecimal.ZERO) < 0) {
                finalAmt = BigDecimal.ZERO;
            }
            result.add(new MemberBreakdown(uid, userNames.get(uid), mTotal, ship, disc, finalAmt));
        }
        return result;
    }

    private List<BigDecimal> allocateAmount(
            BigDecimal total,
            List<Long> userIds,
            Map<Long, BigDecimal> userItemsMap,
            BigDecimal itemsSum,
            boolean equalSplit
    ) {
        int n = userIds.size();
        List<BigDecimal> floors = new ArrayList<>(Collections.nCopies(n, BigDecimal.ZERO));
        if (total.compareTo(BigDecimal.ZERO) <= 0 || n == 0) {
            return floors;
        }
        long targetInt = total.setScale(0, RoundingMode.HALF_UP).longValue();
        double[] exacts = new double[n];
        long floorSum = 0;
        for (int i = 0; i < n; i++) {
            double ratio = (equalSplit || itemsSum.compareTo(BigDecimal.ZERO) <= 0)
                    ? (1.0 / n)
                    : userItemsMap.get(userIds.get(i)).doubleValue() / itemsSum.doubleValue();
            exacts[i] = targetInt * ratio;
            long fl = (long) Math.floor(exacts[i]);
            floors.set(i, BigDecimal.valueOf(fl));
            floorSum += fl;
        }

        long remainder = targetInt - floorSum;
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) order.add(i);
        order.sort((a, b) -> Double.compare(exacts[b] - Math.floor(exacts[b]), exacts[a] - Math.floor(exacts[a])));
        for (int i = 0; i < remainder && i < n; i++) {
            int idx = order.get(i);
            floors.set(idx, floors.get(idx).add(BigDecimal.ONE));
        }
        return floors;
    }

    private BigDecimal nonNeg(BigDecimal v) {
        return v == null || v.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : v;
    }

    private GroupOrderDto toDto(GroupOrderSession s) {
        List<GroupOrderItem> items = itemRepository.findBySessionIdOrderByCreatedAtAsc(s.getId());
        List<Map<String, Object>> itemMaps = items.stream().map(it -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", it.getId());
            m.put("userId", it.getUser().getId());
            m.put("userName", it.getUser().getFullName());
            m.put("itemName", it.getItemName());
            m.put("quantity", it.getQuantity());
            m.put("unitPrice", it.getUnitPrice());
            m.put("note", it.getNote());
            return m;
        }).toList();
        Map<String, Integer> qtyByItem = new LinkedHashMap<>();
        Map<String, BigDecimal> priceByItem = new LinkedHashMap<>();
        for (GroupOrderItem it : items) {
            String key = it.getItemName().trim() + (it.getNote() != null && !it.getNote().isBlank() ? " (" + it.getNote().trim() + ")" : "");
            qtyByItem.merge(key, it.getQuantity(), Integer::sum);
            priceByItem.putIfAbsent(key, it.getUnitPrice());
        }
        List<Map<String, Object>> aggregated = qtyByItem.entrySet().stream().map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", e.getKey());
            m.put("quantity", e.getValue());
            m.put("unitPrice", priceByItem.get(e.getKey()));
            return m;
        }).toList();

        return new GroupOrderDto(
                s.getId(),
                s.getGroup().getId(),
                s.getCreator().getId(),
                s.getCreator().getFullName(),
                s.getStoreName(),
                s.getSourceUrl(),
                s.getShippingSplitMode(),
                s.getShippingFee(),
                s.getFreeshipDiscount(),
                s.getOrderDiscount(),
                s.getStatus(),
                s.getConvertedExpenseId(),
                s.getDeadline(),
                itemMaps,
                aggregated,
                calculateBreakdown(items, s)
        );
    }
}

