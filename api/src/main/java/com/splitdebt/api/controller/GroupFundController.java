/**
 * Trách nhiệm file: API endpoints quản lý Quỹ nhóm (Thủ quỹ ảo) — Góp quỹ, Chi từ quỹ, Hoàn tiền cuối chuyến.
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupFundTransaction;
import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupFundTransactionType;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.exception.GroupNotFoundException;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.GroupFundTransactionRepository;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.GroupAccessService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

@Tag(name = "8. Group Fund", description = "Thủ quỹ ảo — Quỹ nhóm tạm ứng và hoàn tiền cuối chuyến")
@RestController
@RequestMapping("/api/v1/groups/{groupId}/fund")
@RequiredArgsConstructor
public class GroupFundController {

    private final GroupFundTransactionRepository fundRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final UserRepository userRepository;
    private final GroupAccessService groupAccessService;

    private User currentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"));
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<Map<String, Object>>> getSummary(@PathVariable Long groupId) {
        User me = currentUser();
        groupAccessService.requireActiveMember(groupId, me.getId());
        return ResponseEntity.ok(ApiResponse.ok(buildSummary(groupId)));
    }

    @PostMapping("/contribute")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> contribute(
            @PathVariable Long groupId,
            @RequestBody MemberFundRequest request) {
        User me = currentUser();
        groupAccessService.requireActiveMember(groupId, me.getId());
        validatePositiveAmount(request != null ? request.getAmount() : null);

        Long targetUserId = request.getUserId() != null ? request.getUserId() : me.getId();
        groupAccessService.requireActiveMember(groupId, targetUserId);
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Không tìm thấy nhóm"));
        User targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy thành viên"));

        fundRepository.save(GroupFundTransaction.builder()
                .group(group)
                .user(targetUser)
                .createdBy(me)
                .type(GroupFundTransactionType.CONTRIBUTION)
                .amount(request.getAmount())
                .note(trimNote(request.getNote(), "Góp quỹ nhóm"))
                .build());

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Đã ghi nhận góp quỹ", buildSummary(groupId)));
    }

    @PostMapping("/spend")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> spend(
            @PathVariable Long groupId,
            @RequestBody SpendFundRequest request) {
        User me = currentUser();
        groupAccessService.requireActiveMember(groupId, me.getId());
        validatePositiveAmount(request != null ? request.getAmount() : null);
        if (request.getNote() == null || request.getNote().isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập nội dung chi từ quỹ");
        }
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Không tìm thấy nhóm"));

        fundRepository.save(GroupFundTransaction.builder()
                .group(group)
                .user(null)
                .createdBy(me)
                .type(GroupFundTransactionType.EXPENSE_PAYOUT)
                .amount(request.getAmount())
                .note(trimNote(request.getNote(), "Chi chung từ quỹ"))
                .build());

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Đã ghi nhận chi từ quỹ nhóm", buildSummary(groupId)));
    }

    @PostMapping("/refund")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> refund(
            @PathVariable Long groupId,
            @RequestBody MemberFundRequest request) {
        User me = currentUser();
        groupAccessService.requireActiveMember(groupId, me.getId());
        validatePositiveAmount(request != null ? request.getAmount() : null);
        if (request.getUserId() == null) {
            throw new IllegalArgumentException("Thiếu thành viên nhận hoàn tiền");
        }
        groupAccessService.requireActiveMember(groupId, request.getUserId());
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Không tìm thấy nhóm"));
        User targetUser = userRepository.findById(request.getUserId())
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy thành viên"));

        fundRepository.save(GroupFundTransaction.builder()
                .group(group)
                .user(targetUser)
                .createdBy(me)
                .type(GroupFundTransactionType.REFUND)
                .amount(request.getAmount())
                .note(trimNote(request.getNote(), "Hoàn tiền thừa từ quỹ"))
                .build());

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Đã ghi nhận hoàn tiền quỹ", buildSummary(groupId)));
    }

    private void validatePositiveAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Số tiền phải lớn hơn 0");
        }
    }

    private String trimNote(String note, String fallback) {
        if (note == null || note.isBlank()) return fallback;
        String trimmed = note.trim();
        return trimmed.length() > 255 ? trimmed.substring(0, 255) : trimmed;
    }

    private Map<String, Object> buildSummary(Long groupId) {
        List<GroupMember> activeMembers = groupMemberRepository.findByGroupIdAndStatus(groupId, GroupMemberStatus.ACTIVE);
        List<GroupFundTransaction> txs = fundRepository.findByGroupIdOrderByCreatedAtDesc(groupId);

        BigDecimal totalContributed = BigDecimal.ZERO;
        BigDecimal totalSpent = BigDecimal.ZERO;
        BigDecimal totalRefunded = BigDecimal.ZERO;

        Map<Long, BigDecimal> contributedByUser = new HashMap<>();
        Map<Long, BigDecimal> refundedByUser = new HashMap<>();

        for (GroupFundTransaction tx : txs) {
            BigDecimal amt = tx.getAmount() != null ? tx.getAmount() : BigDecimal.ZERO;
            switch (tx.getType()) {
                case CONTRIBUTION -> {
                    totalContributed = totalContributed.add(amt);
                    if (tx.getUser() != null) {
                        contributedByUser.merge(tx.getUser().getId(), amt, BigDecimal::add);
                    }
                }
                case EXPENSE_PAYOUT -> totalSpent = totalSpent.add(amt);
                case REFUND -> {
                    totalRefunded = totalRefunded.add(amt);
                    if (tx.getUser() != null) {
                        refundedByUser.merge(tx.getUser().getId(), amt, BigDecimal::add);
                    }
                }
            }
        }

        BigDecimal currentBalance = totalContributed.subtract(totalSpent).subtract(totalRefunded);
        int memberCount = activeMembers.size();
        BigDecimal equalShare = memberCount > 0
                ? totalSpent.divide(BigDecimal.valueOf(memberCount), 0, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        List<Map<String, Object>> memberBalances = new ArrayList<>();
        for (GroupMember gm : activeMembers) {
            User u = gm.getUser();
            BigDecimal contributed = contributedByUser.getOrDefault(u.getId(), BigDecimal.ZERO);
            BigDecimal refunded = refundedByUser.getOrDefault(u.getId(), BigDecimal.ZERO);
            BigDecimal net = contributed.subtract(equalShare).subtract(refunded);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", u.getId());
            row.put("fullName", u.getFullName());
            row.put("contributed", contributed);
            row.put("equalShare", equalShare);
            row.put("refunded", refunded);
            row.put("netRefundOrTopUp", net);
            memberBalances.add(row);
        }

        List<Map<String, Object>> txMaps = txs.stream().map(tx -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", tx.getId());
            m.put("type", tx.getType().name());
            m.put("amount", tx.getAmount());
            m.put("note", tx.getNote());
            m.put("userId", tx.getUser() != null ? tx.getUser().getId() : null);
            m.put("userName", tx.getUser() != null ? tx.getUser().getFullName() : null);
            m.put("createdByName", tx.getCreatedBy() != null ? tx.getCreatedBy().getFullName() : null);
            m.put("createdAt", tx.getCreatedAt() != null ? tx.getCreatedAt().toString() : null);
            return m;
        }).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("currentBalance", currentBalance);
        result.put("totalContributed", totalContributed);
        result.put("totalSpent", totalSpent);
        result.put("totalRefunded", totalRefunded);
        result.put("memberBalances", memberBalances);
        result.put("transactions", txMaps);
        return result;
    }

    @Data
    public static class MemberFundRequest {
        private Long userId;
        private BigDecimal amount;
        private String note;
    }

    @Data
    public static class SpendFundRequest {
        private BigDecimal amount;
        private String note;
    }
}

