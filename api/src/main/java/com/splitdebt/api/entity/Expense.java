/**
 * Trách nhiệm file: Ánh xạ thực thể Expense với dữ liệu được lưu trong cơ sở dữ liệu.
 */

package com.splitdebt.api.entity;

import com.splitdebt.api.entity.enums.ExpenseConfirmationStatus;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "expenses")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Expense extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private Category category;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payer_id", nullable = false)
    private User payer;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "total_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "expense_date", nullable = false)
    private LocalDate expenseDate;

    @Column(name = "receipt_url", columnDefinition = "TEXT")
    private String receiptUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "confirmation_status", length = 30)
    @Builder.Default
    private ExpenseConfirmationStatus confirmationStatus = ExpenseConfirmationStatus.PENDING_CONFIRMATION;

    @Column(name = "edited_at")
    private LocalDateTime editedAt;

    @Column(name = "share_token", unique = true, length = 64)
    private String shareToken;
}
