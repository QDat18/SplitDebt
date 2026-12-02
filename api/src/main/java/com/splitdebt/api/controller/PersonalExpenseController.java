/**
 * Trách nhiệm file: API Chi tiêu cá nhân ngoài nhóm (hỗ trợ lọc theo tháng).
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.entity.PersonalExpense;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.exception.GroupPermissionException;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.PersonalExpenseRepository;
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
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "10. Personal Expenses", description = "Chi tiêu cá nhân ngoài nhóm")
@RestController
@RequestMapping("/api/v1/personal-expenses")
@RequiredArgsConstructor
public class PersonalExpenseController {

    private final PersonalExpenseRepository personalExpenseRepository;
    private final UserRepository userRepository;

    private User currentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"));
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> list(
            @RequestParam(required = false) String month) {
        User user = currentUser();
        YearMonth ym = (month != null && !month.isBlank()) ? YearMonth.parse(month) : YearMonth.now();
        List<Map<String, Object>> result = personalExpenseRepository
                .findByUserIdOrderByExpenseDateDescIdDesc(user.getId())
                .stream()
                .filter(e -> YearMonth.from(e.getExpenseDate()).equals(ym))
                .map(this::toMap)
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    @PostMapping
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @RequestBody CreatePersonalExpenseRequest request) {
        if (request.getTitle() == null || request.getTitle().isBlank()
                || request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Tên khoản chi và số tiền phải hợp lệ");
        }
        User user = currentUser();
        PersonalExpense saved = personalExpenseRepository.save(PersonalExpense.builder()
                .user(user)
                .title(request.getTitle().trim())
                .categoryName(request.getCategoryName() != null && !request.getCategoryName().isBlank()
                        ? request.getCategoryName().trim() : "Cá nhân")
                .amount(request.getAmount())
                .expenseDate(request.getExpenseDate() != null ? request.getExpenseDate() : LocalDate.now())
                .note(request.getNote() != null ? request.getNote().trim() : null)
                .build());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(toMap(saved)));
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        User user = currentUser();
        PersonalExpense pe = personalExpenseRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khoản chi cá nhân"));
        if (!pe.getUser().getId().equals(user.getId())) {
            throw new GroupPermissionException("Bạn không có quyền xóa khoản chi này");
        }
        personalExpenseRepository.delete(pe);
        return ResponseEntity.ok(ApiResponse.ok(null));
    }

    private Map<String, Object> toMap(PersonalExpense e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("title", e.getTitle());
        m.put("categoryName", e.getCategoryName());
        m.put("amount", e.getAmount());
        m.put("expenseDate", e.getExpenseDate().toString());
        m.put("note", e.getNote());
        return m;
    }

    @Data
    public static class CreatePersonalExpenseRequest {
        private String title;
        private String categoryName;
        private BigDecimal amount;
        private LocalDate expenseDate;
        private String note;
    }
}

