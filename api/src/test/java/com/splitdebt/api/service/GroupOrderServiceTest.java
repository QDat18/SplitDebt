package com.splitdebt.api.service;

import com.splitdebt.api.entity.GroupOrderItem;
import com.splitdebt.api.entity.GroupOrderSession;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.ShippingSplitMode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class GroupOrderServiceTest {

    @Test
    void calculateBreakdown_freeshipOrderDiscountAndLargestRemainder() {
        GroupOrderService service = new GroupOrderService(
                null, null, null, null, null, null, null, null
        );

        User u1 = User.builder().id(1L).fullName("An").build();
        User u2 = User.builder().id(2L).fullName("Dat").build();
        User u3 = User.builder().id(3L).fullName("Duy").build();

        // Items total: 30k + 30k + 40k = 100k
        List<GroupOrderItem> items = List.of(
                GroupOrderItem.builder().user(u1).itemName("Tra sua").quantity(1).unitPrice(BigDecimal.valueOf(30000)).build(),
                GroupOrderItem.builder().user(u2).itemName("Com ga").quantity(1).unitPrice(BigDecimal.valueOf(30000)).build(),
                GroupOrderItem.builder().user(u3).itemName("Lau mini").quantity(1).unitPrice(BigDecimal.valueOf(40000)).build()
        );

        // Shipping 25k - Freeship 15k = 10k net shipping; Order discount = 20k
        // Expected grand total = 100k + 10k - 20k = 90k
        GroupOrderSession session = GroupOrderSession.builder()
                .shippingFee(BigDecimal.valueOf(25000))
                .freeshipDiscount(BigDecimal.valueOf(15000))
                .orderDiscount(BigDecimal.valueOf(20000))
                .shippingSplitMode(ShippingSplitMode.PROPORTIONAL)
                .build();

        var breakdown = service.calculateBreakdown(items, session);
        assertEquals(3, breakdown.size());

        BigDecimal sumFinal = breakdown.stream()
                .map(GroupOrderService.MemberBreakdown::finalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, BigDecimal.valueOf(90000).compareTo(sumFinal));

        // u1 (30%): +3k ship - 6k discount = 27k
        assertEquals(0, BigDecimal.valueOf(27000).compareTo(breakdown.get(0).finalAmount()));
        // u3 (40%): +4k ship - 8k discount = 36k
        assertEquals(0, BigDecimal.valueOf(36000).compareTo(breakdown.get(2).finalAmount()));
    }
}

