/**
 * Trách nhiệm file: Thực thể lưu sổ nợ nhanh 1-1 (cho vay / đi vay ngoài nhóm).
 */

package com.splitdebt.api.entity;

import com.splitdebt.api.entity.enums.IouDirection;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "quick_ious")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QuickIou extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "counterparty_name", nullable = false, length = 120)
    private String counterpartyName;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 20)
    private IouDirection direction;

    @Column(name = "amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(name = "note", length = 300)
    private String note;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "settled", nullable = false)
    @Builder.Default
    private Boolean settled = false;

    @Column(name = "settled_at")
    private LocalDateTime settledAt;
}

