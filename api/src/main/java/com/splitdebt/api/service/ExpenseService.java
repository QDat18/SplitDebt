/**
 * Trách nhiệm file: Định nghĩa hoặc thực thi nghiệp vụ Expense Service dùng chung cho các controller backend.
 */

package com.splitdebt.api.service;

import com.splitdebt.api.dto.request.ConfirmExpenseRequest;
import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.dto.response.ExpenseResponse;

import java.util.List;

public interface ExpenseService {

    ExpenseResponse createExpense(CreateExpenseRequest request, Long currentUserId);

    ExpenseResponse getExpenseById(Long id, Long currentUserId);

    List<ExpenseResponse> getExpensesByGroupId(Long groupId, Long currentUserId);

    /**
     * Một trang của tab "Chi tiêu".
     * @param filter ALL (mặc định), PENDING_ME (chờ tôi duyệt), DISPUTED (cần xem lại)
     */
    com.splitdebt.api.dto.response.ExpensePageResponse getExpensePageByGroupId(
            Long groupId, Long currentUserId, int page, int size, String filter);

    ExpenseResponse updateExpense(Long id, CreateExpenseRequest request, Long currentUserId);

    ExpenseResponse confirmExpense(Long id, ConfirmExpenseRequest request, Long currentUserId);

    void deleteExpense(Long id, Long currentUserId);
}
