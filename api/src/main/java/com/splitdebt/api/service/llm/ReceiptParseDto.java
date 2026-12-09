package com.splitdebt.api.service.llm;

import java.util.List;

public record ReceiptParseDto(
        String storeName,
        List<Item> items,
        double discount,
        double vat,
        double total,
        boolean totalMismatch,
        boolean viaAi
) {
    public record Item(
            String name,
            double quantity,
            double unitPrice,
            double lineTotal
    ) {}
}

