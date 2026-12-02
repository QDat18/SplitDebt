/**
 * Trách nhiệm file: API Sổ nợ nhanh 1-1 (Quick IOU) cho vay / đi vay ngoài nhóm.
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.entity.QuickIou;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.IouDirection;
import com.splitdebt.api.exception.GroupPermissionException;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.QuickIouRepository;
import com.splitdebt.api.repository.UserRepository;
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
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "11. Quick IOUs", description = "Sổ nợ nhanh 1-1 ngoài nhóm")
@RestController
@RequestMapping("/api/v1/ious")
@RequiredArgsConstructor
public class QuickIouController {

    private final QuickIouRepository iouRepository;
    private final UserRepository userRepository;

    private User currentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"));
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<Map<String, Object>>> list() {
        User user = currentUser();
        List<QuickIou> all = iouRepository.findByUserIdOrderBySettledAscCreatedAtDesc(user.getId());

        BigDecimal totalToReceive = all.stream()
                .filter(i -> !Boolean.TRUE.equals(i.getSettled()) && i.getDirection() == IouDirection.LEND)
                .map(QuickIou::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalToPay = all.stream()
                .filter(i -> !Boolean.TRUE.equals(i.getSettled()) && i.getDirection() == IouDirection.BORROW)
                .map(QuickIou::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("totalToReceive", totalToReceive);
        body.put("totalToPay", totalToPay);
        body.put("items", all.stream().map(this::toMap).toList());
        return ResponseEntity.ok(ApiResponse.ok(body));
    }

    @PostMapping
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(@RequestBody CreateIouRequest request) {
        if (request.getCounterpartyName() == null || request.getCounterpartyName().isBlank()
                || request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0
                || request.getDirection() == null) {
            throw new IllegalArgumentException("Tên người liên quan, chiều nợ và số tiền phải hợp lệ");
        }
        User user = currentUser();
        QuickIou saved = iouRepository.save(QuickIou.builder()
                .user(user)
                .counterpartyName(request.getCounterpartyName().trim())
                .direction(request.getDirection())
                .amount(request.getAmount())
                .note(request.getNote() != null ? request.getNote().trim() : null)
                .dueDate(request.getDueDate())
                .settled(false)
                .build());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(toMap(saved)));
    }

    @PostMapping("/{id}/settle")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> settle(@PathVariable Long id) {
        User user = currentUser();
        QuickIou iou = iouRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khoản nợ"));
        if (!iou.getUser().getId().equals(user.getId())) {
            throw new GroupPermissionException("Bạn không có quyền cập nhật khoản nợ này");
        }
        iou.setSettled(true);
        iou.setSettledAt(LocalDateTime.now());
        return ResponseEntity.ok(ApiResponse.ok(toMap(iouRepository.save(iou))));
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        User user = currentUser();
        QuickIou iou = iouRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khoản nợ"));
        if (!iou.getUser().getId().equals(user.getId())) {
            throw new GroupPermissionException("Bạn không có quyền xóa khoản nợ này");
        }
        iouRepository.delete(iou);
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    private Map<String, Object> toMap(QuickIou i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", i.getId());
        m.put("counterpartyName", i.getCounterpartyName());
        m.put("direction", i.getDirection().name());
        m.put("amount", i.getAmount());
        m.put("note", i.getNote());
        m.put("dueDate", i.getDueDate() != null ? i.getDueDate().toString() : null);
        m.put("settled", Boolean.TRUE.equals(i.getSettled()));
        m.put("settledAt", i.getSettledAt() != null ? i.getSettledAt().toString() : null);
        return m;
    }

    @Data
    public static class CreateIouRequest {
        private String counterpartyName;
        private IouDirection direction;
        private BigDecimal amount;
        private String note;
        private LocalDate dueDate;
    }
}

