package com.splitdebt.api.service.llm;

import java.util.List;

public record BotIntentDto(
        String intent,
        Double amount,
        String title,
        String payerKey,
        List<String> participantKeys,
        Boolean includeSender,
        String confidence,
        String clarifyQuestion,
        /** true khi câu có nghĩa "bao / khao / đãi" — người trả chịu hết, không ai nợ. */
        Boolean treat
) {
    /** Giữ tương thích với chỗ gọi cũ (chưa có trường treat). */
    public BotIntentDto(String intent, Double amount, String title, String payerKey, List<String> participantKeys,
                        Boolean includeSender, String confidence, String clarifyQuestion) {
        this(intent, amount, title, payerKey, participantKeys, includeSender, confidence, clarifyQuestion, false);
    }
}

