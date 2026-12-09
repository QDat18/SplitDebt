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
        String clarifyQuestion
) {}

