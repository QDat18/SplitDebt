package com.splitdebt.api.dto.response;

import java.math.BigDecimal;
import java.util.List;

/**
 * Trách nhiệm file: Một trang của tab "Chi tiêu" trong nhóm (GET /api/v1/expenses/group/{id}/page).
 *
 * @param items             các khoản chi của trang này (mới thêm trước)
 * @param page              số trang (bắt đầu từ 0)
 * @param size              số khoản mỗi trang
 * @param totalElements     tổng số khoản khớp bộ lọc
 * @param hasMore           còn trang sau không
 * @param groupTotalAmount  tổng tiền mọi khoản chi của nhóm (không phụ thuộc bộ lọc/trang) cho phần đầu màn hình
 * @param groupExpenseCount tổng số khoản chi của nhóm (không phụ thuộc bộ lọc)
 */
public record ExpensePageResponse(
        List<ExpenseResponse> items,
        int page,
        int size,
        long totalElements,
        boolean hasMore,
        BigDecimal groupTotalAmount,
        long groupExpenseCount
) {}
