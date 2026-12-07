/**
 * Trách nhiệm file: Khai báo truy vấn và thao tác lưu trữ cho Expense Repository bằng Spring Data JPA.
 */

package com.splitdebt.api.repository;

import com.splitdebt.api.entity.Expense;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ExpenseRepository
        extends JpaRepository<Expense, Long> {

    @EntityGraph(attributePaths = {
            "category",
            "payer",
            "group"
    })
    Optional<Expense> findByShareToken(String shareToken);

    // DEV4: thống kê theo khoảng ngày
    @EntityGraph(attributePaths = {
            "category",
            "payer",
            "group"
    })
    List<Expense> findByGroupIdAndExpenseDateBetween(
            Long groupId,
            LocalDate from,
            LocalDate to
    );

    // DEV2: lấy toàn bộ expense của group
    @EntityGraph(attributePaths = {
            "category",
            "payer",
            "group"
    })
    List<Expense> findByGroupId(Long groupId);

    // DEV2: lịch sử expense mới nhất trước
    @EntityGraph(attributePaths = {
            "category",
            "payer",
            "group"
    })
    List<Expense> findByGroupIdOrderByExpenseDateDesc(Long groupId);

    @EntityGraph(attributePaths = {
            "category",
            "payer",
            "group"
    })
    List<Expense> findByPayerId(Long payerId);
}
