/**
 * Trách nhiệm file: API Quản lý ngân sách cá nhân theo tháng và tính thực chi cá nhân từ các nhóm.
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.entity.ExpenseParticipant;
import com.splitdebt.api.entity.PersonalBudget;
import com.splitdebt.api.entity.PersonalExpense;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.ExpenseParticipantRepository;
import com.splitdebt.api.repository.PersonalBudgetRepository;
import com.splitdebt.api.repository.PersonalExpenseRepository;
import com.splitdebt.api.repository.UserRepository;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "8. Budgets", description = "Ngân sách chi tiêu cá nhân")
@RestController
@RequestMapping("/api/v1/budgets")
@RequiredArgsConstructor
public class BudgetController {

    private final PersonalBudgetRepository budgetRepository;
    private final ExpenseParticipantRepository participantRepository;
    private final PersonalExpenseRepository personalExpenseRepository;
    private final UserRepository userRepository;

    private User currentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"));
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMonthlyBudget(
            @RequestParam(required = false) String month) {
        User user = currentUser();
        YearMonth ym = (month != null && !month.isBlank()) ? YearMonth.parse(month) : YearMonth.now();
        String monthKey = ym.toString();

        BigDecimal limit = budgetRepository.findByUserIdAndMonthYear(user.getId(), monthKey)
                .map(PersonalBudget::getLimitAmount)
                .orElse(BigDecimal.ZERO);

        List<ExpenseParticipant> parts = participantRepository.findByUserId(user.getId());
        BigDecimal groupSpent = parts.stream()
                .filter(p -> p.getExpense() != null && p.getExpense().getExpenseDate() != null)
                .filter(p -> YearMonth.from(p.getExpense().getExpenseDate()).equals(ym))
                .map(p -> p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal personalSpent = personalExpenseRepository
                .findByUserIdOrderByExpenseDateDescIdDesc(user.getId())
                .stream()
                .filter(e -> YearMonth.from(e.getExpenseDate()).equals(ym))
                .map(PersonalExpense::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal actualSpent = groupSpent.add(personalSpent);

        double usagePercent = limit.compareTo(BigDecimal.ZERO) > 0
                ? actualSpent.multiply(BigDecimal.valueOf(100))
                        .divide(limit, 1, RoundingMode.HALF_UP)
                        .doubleValue()
                : 0.0;

        String alertLevel = "OK";
        if (limit.compareTo(BigDecimal.ZERO) > 0) {
            if (usagePercent >= 100.0) {
                alertLevel = "EXCEEDED_100";
            } else if (usagePercent >= 80.0) {
                alertLevel = "WARNING_80";
            }
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("month", monthKey);
        body.put("limitAmount", limit);
        body.put("groupSpent", groupSpent);
        body.put("personalSpent", personalSpent);
        body.put("actualSpent", actualSpent);
        body.put("remainingAmount", limit.subtract(actualSpent));
        body.put("usagePercent", usagePercent);
        body.put("alertLevel", alertLevel);
        return ResponseEntity.ok(ApiResponse.ok(body));
    }

    @PutMapping
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, Object>>> setMonthlyBudget(
            @RequestBody SetBudgetRequest request) {
        if (request == null || request.getLimitAmount() == null
                || request.getLimitAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Hạn mức ngân sách phải lớn hơn 0");
        }
        User user = currentUser();
        YearMonth ym = (request.getMonth() != null && !request.getMonth().isBlank())
                ? YearMonth.parse(request.getMonth())
                : YearMonth.now();
        String monthKey = ym.toString();

        PersonalBudget budget = budgetRepository.findByUserIdAndMonthYear(user.getId(), monthKey)
                .orElseGet(() -> PersonalBudget.builder().user(user).monthYear(monthKey).build());
        budget.setLimitAmount(request.getLimitAmount());
        budgetRepository.save(budget);

        return getMonthlyBudget(monthKey);
    }

    @Data
    public static class SetBudgetRequest {
        private String month;
        private BigDecimal limitAmount;
    }
}

