/**
 * Trách nhiệm file: API Khoản chi định kỳ hàng tháng cho nhóm ở ghép (tiền trọ, điện, nước, internet).
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.dto.request.ExpenseParticipantRequest;
import com.splitdebt.api.dto.response.ExpenseResponse;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.RecurringExpense;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.SplitType;
import com.splitdebt.api.exception.GroupPermissionException;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.RecurringExpenseRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.ExpenseService;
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
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "9. Recurring Expenses", description = "Khoản chi định kỳ hàng tháng")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class RecurringExpenseController {

    private final RecurringExpenseRepository recurringRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final UserRepository userRepository;
    private final GroupAccessService groupAccessService;
    private final ExpenseService expenseService;

    private Long currentUserId() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"))
                .getId();
    }

    @GetMapping("/groups/{groupId}/recurring")
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> list(@PathVariable Long groupId) {
        groupAccessService.requireActiveMember(groupId, currentUserId());
        List<Map<String, Object>> result = recurringRepository
                .findByGroupIdAndActiveTrueOrderByDayOfMonthAsc(groupId)
                .stream()
                .map(this::toMap)
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    @PostMapping("/groups/{groupId}/recurring")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @PathVariable Long groupId,
            @RequestBody CreateRecurringRequest request) {
        Long uid = currentUserId();
        groupAccessService.requireActiveMember(groupId, uid);
        if (request.getTitle() == null || request.getTitle().isBlank()
                || request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Tên và số tiền khoản chi định kỳ không hợp lệ");
        }
        int day = request.getDayOfMonth() != null ? Math.min(28, Math.max(1, request.getDayOfMonth())) : 1;
        LocalDate today = LocalDate.now();
        LocalDate nextRun = today.withDayOfMonth(Math.min(day, today.lengthOfMonth()));
        if (!nextRun.isAfter(today)) {
            nextRun = nextRun.plusMonths(1);
        }

        Group group = groupRepository.findById(groupId).orElseThrow();
        User payer = userRepository.findById(uid).orElseThrow();

        RecurringExpense saved = recurringRepository.save(RecurringExpense.builder()
                .group(group)
                .payer(payer)
                .title(request.getTitle().trim())
                .amount(request.getAmount())
                .dayOfMonth(day)
                .nextRunDate(nextRun)
                .active(true)
                .build());

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(toMap(saved)));
    }

    @PostMapping("/recurring/{id}/trigger")
    @Transactional
    public ResponseEntity<ApiResponse<ExpenseResponse>> triggerNow(@PathVariable Long id) {
        Long uid = currentUserId();
        RecurringExpense rec = recurringRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khoản chi định kỳ"));
        groupAccessService.requireActiveMember(rec.getGroup().getId(), uid);

        List<GroupMember> activeMembers = groupMemberRepository.findByGroupId(rec.getGroup().getId()).stream()
                .filter(m -> m.getStatus() == GroupMemberStatus.ACTIVE)
                .toList();

        CreateExpenseRequest req = new CreateExpenseRequest();
        req.setGroupId(rec.getGroup().getId());
        req.setPayerId(rec.getPayer().getId());
        req.setTitle(rec.getTitle() + " (Định kỳ)");
        req.setDescription("Khoản chi định kỳ hàng tháng");
        req.setTotalAmount(rec.getAmount());
        req.setExpenseDate(LocalDate.now());
        req.setSplitType(SplitType.EQUAL);
        req.setParticipants(activeMembers.stream().map(m -> {
            ExpenseParticipantRequest pr = new ExpenseParticipantRequest();
            pr.setUserId(m.getUser().getId());
            return pr;
        }).toList());

        ExpenseResponse created = expenseService.createExpense(req, uid);
        rec.setNextRunDate(rec.getNextRunDate().plusMonths(1));
        recurringRepository.save(rec);
        return ResponseEntity.ok(ApiResponse.ok(created));
    }

    @DeleteMapping("/recurring/{id}")
    @Transactional
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        Long uid = currentUserId();
        RecurringExpense rec = recurringRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khoản chi định kỳ"));
        groupAccessService.requireActiveMember(rec.getGroup().getId(), uid);
        if (!rec.getPayer().getId().equals(uid)) {
            throw new GroupPermissionException("Chỉ người tạo khoản chi định kỳ được xóa");
        }
        rec.setActive(false);
        recurringRepository.save(rec);
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    private Map<String, Object> toMap(RecurringExpense r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("groupId", r.getGroup().getId());
        m.put("payerId", r.getPayer().getId());
        m.put("payerName", r.getPayer().getFullName());
        m.put("title", r.getTitle());
        m.put("amount", r.getAmount());
        m.put("dayOfMonth", r.getDayOfMonth());
        m.put("nextRunDate", r.getNextRunDate().toString());
        return m;
    }

    @Data
    public static class CreateRecurringRequest {
        private String title;
        private BigDecimal amount;
        private Integer dayOfMonth;
    }
}

