package com.splitdebt.api.service.llm;

import java.util.Map;

public interface LlmClient {

    enum Status {
        OK,
        DISABLED,
        TIMEOUT,
        INVALID_JSON,
        RATE_LIMITED,
        ERROR
    }

    record Request(
            String feature,
            Long groupId,
            Long userId,
            String systemPrompt,
            String userMessage,
            Map<String, Object> jsonSchema
    ) {}

    record Result<T>(
            Status status,
            T data,
            int inputTokens,
            int outputTokens,
            long latencyMs,
            String errorMessage
    ) {
        public boolean isOk() {
            return status == Status.OK && data != null;
        }

        public static <T> Result<T> ok(T data, int inTok, int outTok, long latencyMs) {
            return new Result<>(Status.OK, data, inTok, outTok, latencyMs, null);
        }

        public static <T> Result<T> fail(Status status, String error, long latencyMs) {
            return new Result<>(status, null, 0, 0, latencyMs, error);
        }
    }

    <T> Result<T> extractJson(Request request, Class<T> responseType);
}

