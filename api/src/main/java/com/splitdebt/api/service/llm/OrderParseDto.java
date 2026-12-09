package com.splitdebt.api.service.llm;

import java.util.List;

public record OrderParseDto(
        List<Item> items,
        double shippingFee,
        double orderDiscount,
        boolean viaAi
) {
    public record Item(
            String memberKey,
            String memberName,
            Long userId,
            String itemName,
            int quantity,
            double unitPrice,
            String note
    ) {}
}

