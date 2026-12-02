/**
 * Trách nhiệm file: Thực thể lưu hạn mức ngân sách chi tiêu cá nhân theo tháng.
 */

package com.splitdebt.api.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(
        name = "personal_budgets",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_user_month_budget", columnNames = {"user_id", "month_year"})
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PersonalBudget extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "month_year", nullable = false, length = 7)
    private String monthYear;

    @Column(name = "limit_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal limitAmount;
}

