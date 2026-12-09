package com.splitdebt.api.service.llm;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/**
 * Điều phối giữa DeepSeek (mặc định) và Anthropic dựa trên app.llm.provider.
 */
@Primary
@Service
@RequiredArgsConstructor
public class RoutingLlmClient implements LlmClient {

    private final LlmProperties properties;
    private final DeepSeekLlmClient deepSeekClient;
    private final AnthropicLlmClient anthropicClient;

    @Override
    public <T> Result<T> extractJson(Request request, Class<T> responseType) {
        if ("anthropic".equalsIgnoreCase(properties.getProvider())) {
            return anthropicClient.extractJson(request, responseType);
        }
        return deepSeekClient.extractJson(request, responseType);
    }
}

