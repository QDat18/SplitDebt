/**
 * Trách nhiệm file: Khai báo truy vấn và thao tác lưu trữ cho Expense Repository bằng Spring Data JPA.
 */

package com.splitdebt.api.repository;

import com.splitdebt.api.entity.Expense;
import com.splitdebt.api.entity.enums.ApprovalStatus;
import com.splitdebt.api.entity.enums.ExpenseConfirmationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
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

    /**
     * Tab "Chi tiêu" của nhóm: khoản vừa thêm luôn ở đầu (ngày chi vẫn hiện trên từng dòng).
     * Trước đây sắp theo ngày chi nên khoản quét từ hoá đơn cũ hơn vài ngày bị đẩy xuống cuối,
     * người dùng tưởng chưa lưu.
     */
    @EntityGraph(attributePaths = {"category", "payer", "group"})
    List<Expense> findByGroupIdOrderByCreatedAtDescIdDesc(Long groupId);

    // ---- Phân trang tab "Chi tiêu" (thứ tự do Pageable: createdAt giảm dần, id giảm dần) ----

    @EntityGraph(attributePaths = {"category", "payer", "group"})
    Page<Expense> findByGroupId(Long groupId, Pageable pageable);

    @EntityGraph(attributePaths = {"category", "payer", "group"})
    Page<Expense> findByGroupIdAndConfirmationStatus(Long groupId, ExpenseConfirmationStatus status, Pageable pageable);

    /** Khoản chi đang chờ người dùng này duyệt. */
    @EntityGraph(attributePaths = {"category", "payer", "group"})
    @Query(value = "select e from Expense e where e.group.id = :groupId and exists ("
            + "select 1 from ExpenseParticipant p where p.expense = e and p.user.id = :userId and p.approvalStatus = :status)",
            countQuery = "select count(e) from Expense e where e.group.id = :groupId and exists ("
            + "select 1 from ExpenseParticipant p where p.expense = e and p.user.id = :userId and p.approvalStatus = :status)")
    Page<Expense> findPendingForUser(@Param("groupId") Long groupId, @Param("userId") Long userId,
                                     @Param("status") ApprovalStatus status, Pageable pageable);

    @Query("select coalesce(sum(e.totalAmount), 0) from Expense e where e.group.id = :groupId")
    BigDecimal sumTotalAmountByGroupId(@Param("groupId") Long groupId);

    long countByGroupId(Long groupId);

    @EntityGraph(attributePaths = {
            "category",
            "payer",
            "group"
    })
    List<Expense> findByPayerId(Long payerId);
}
