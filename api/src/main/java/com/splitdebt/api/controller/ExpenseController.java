/**
 * Trách nhiệm file: Cung cấp các HTTP endpoint của Expense Controller, nhận request đã xác thực và chuyển xử lý xuống tầng nghiệp vụ.
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.dto.request.ConfirmExpenseRequest;
import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.dto.response.ExpenseResponse;
import com.splitdebt.api.service.ExpenseService;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.exception.UserNotFoundException;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "3. Expenses", description = "Các API quản lý khoản chi tiêu và các thuật toán chia tiền")
@RestController
@RequestMapping("/api/v1/expenses")
@RequiredArgsConstructor
public class ExpenseController {

    private final ExpenseService expenseService;
    private final UserRepository userRepository;

    private Long currentUserId() {
        String email = org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"))
                .getId();
    }

    // POST /api/v1/expenses - Tao khoản chi tiêu moi (ho tro 4 thuat toan chia tien + chia theo mon)
    @PostMapping
    public ResponseEntity<ApiResponse<ExpenseResponse>> createExpense(@RequestBody CreateExpenseRequest request) {
        ExpenseResponse response = expenseService.createExpense(request, currentUserId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(response, "Tao khoan chi tieu thanh cong"));
    }

    // GET /api/v1/expenses/{id} - Xem chi tiet khoản chi tieu
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ExpenseResponse>> getExpenseById(@PathVariable Long id) {
        ExpenseResponse response = expenseService.getExpenseById(id, currentUserId());
        return ResponseEntity.ok(ApiResponse.success(response, "Lay chi tiet khoan chi tieu thanh cong"));
    }

    // GET /api/v1/expenses/group/{groupId} - Lay tat ca chi tieu trong nhom
    @GetMapping("/group/{groupId}")
    public ResponseEntity<ApiResponse<List<ExpenseResponse>>> getExpensesByGroupId(@PathVariable Long groupId) {
        List<ExpenseResponse> response = expenseService.getExpensesByGroupId(groupId, currentUserId());
        return ResponseEntity.ok(ApiResponse.success(response, "Lay danh sach chi tieu trong nhom thanh cong"));
    }

    // GET /api/v1/expenses/group/{groupId}/page?page=0&size=20&filter=ALL|PENDING_ME|DISPUTED
    // Phân trang tab "Chi tiêu": khoản mới thêm trước, kèm tổng tiền của cả nhóm.
    @GetMapping("/group/{groupId}/page")
    public ResponseEntity<ApiResponse<com.splitdebt.api.dto.response.ExpensePageResponse>> getExpensePage(
            @PathVariable Long groupId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "ALL") String filter) {
        return ResponseEntity.ok(ApiResponse.success(
                expenseService.getExpensePageByGroupId(groupId, currentUserId(), page, size, filter),
                "Lay trang chi tieu thanh cong"));
    }

    // PUT /api/v1/expenses/{id} - Cap nhat khoản chi tieu (check khoa logic khi da chot nợ)
    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<ExpenseResponse>> updateExpense(
            @PathVariable Long id,
            @RequestBody CreateExpenseRequest request) {
        ExpenseResponse response = expenseService.updateExpense(id, request, currentUserId());
        return ResponseEntity.ok(ApiResponse.success(response, "Cap nhat khoan chi tieu thanh cong"));
    }

    // POST /api/v1/expenses/{id}/confirm - Thanh vien xac nhan dong y hoac tu choi kem binh luan
    @PostMapping("/{id}/confirm")
    public ResponseEntity<ApiResponse<ExpenseResponse>> confirmExpense(
            @PathVariable Long id,
            @RequestBody ConfirmExpenseRequest request) {
        ExpenseResponse response = expenseService.confirmExpense(id, request, currentUserId());
        return ResponseEntity.ok(ApiResponse.success(response, "Cap nhat xac nhan khoan chi thanh cong"));
    }

    // DELETE /api/v1/expenses/{id} - Xoa khoản chi tieu (check khoa logic khi da chot nợ)
    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteExpense(@PathVariable Long id) {
        expenseService.deleteExpense(id, currentUserId());
        return ResponseEntity.ok(ApiResponse.success(null, "Xoa khoan chi tieu thanh cong"));
    }
}
