/**
 * Trách nhiệm file: Ánh xạ thực thể phiên đặt đơn nhóm liên kết GrabFood / ShopeeFood.
 */

package com.splitdebt.api.entity;

import com.splitdebt.api.entity.enums.GroupOrderStatus;
import com.splitdebt.api.entity.enums.ShippingSplitMode;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "group_order_sessions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GroupOrderSession extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "creator_id", nullable = false)
    private User creator;

    @Column(name = "store_name", nullable = false, length = 200)
    private String storeName;

    @Column(name = "source_url", columnDefinition = "TEXT")
    private String sourceUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "shipping_split_mode", nullable = false, length = 20)
    @Builder.Default
    private ShippingSplitMode shippingSplitMode = ShippingSplitMode.PROPORTIONAL;

    @Enumerated(EnumType.STRING)
    @Column(name = "discount_split_mode", nullable = false, length = 20)
    @Builder.Default
    private ShippingSplitMode discountSplitMode = ShippingSplitMode.PROPORTIONAL;

    @Column(name = "paid_from_fund", nullable = false)
    @Builder.Default
    private boolean paidFromFund = false;

    @Column(name = "deadline_warning_sent", columnDefinition = "boolean not null default false")
    @Builder.Default
    private boolean deadlineWarningSent = false;

    @Column(name = "share_token", unique = true, length = 36)
    private String shareToken;

    @PrePersist
    private void ensureShareToken() {
        if (shareToken == null || shareToken.isBlank()) {
            shareToken = java.util.UUID.randomUUID().toString();
        }
    }

    @Column(name = "shipping_fee", precision = 15, scale = 2)
    @Builder.Default
    private BigDecimal shippingFee = BigDecimal.ZERO;

    @Column(name = "freeship_discount", precision = 15, scale = 2)
    @Builder.Default
    private BigDecimal freeshipDiscount = BigDecimal.ZERO;

    @Column(name = "order_discount", precision = 15, scale = 2)
    @Builder.Default
    private BigDecimal orderDiscount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private GroupOrderStatus status = GroupOrderStatus.OPEN;

    @Column(name = "converted_expense_id")
    private Long convertedExpenseId;

    @Column(name = "deadline")
    private java.time.LocalDateTime deadline;
}

