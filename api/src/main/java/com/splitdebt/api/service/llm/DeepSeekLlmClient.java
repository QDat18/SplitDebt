package com.splitdebt.api.service.llm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Client gọi DeepSeek Chat Completions API (OpenAI-compatible JSON mode)
 * với cơ chế timeout, retry giới hạn và circuit breaker.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeepSeekLlmClient implements LlmClient {

    private static final int CIRCUIT_FAILURE_THRESHOLD = 3;
    private static final long CIRCUIT_OPEN_MS = 60_000L;
    private static final int MAX_ATTEMPTS = 2;
    private static final long RETRY_BACKOFF_MS = 250L;

    private final LlmProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicLong circuitOpenUntilMs = new AtomicLong(0L);

    @Override
    public <T> Result<T> extractJson(Request request, Class<T> responseType) {
        if (!properties.isEnabled() || properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            return Result.fail(Status.DISABLED, "LLM is disabled or missing API key", 0L);
        }

        if (System.currentTimeMillis() < circuitOpenUntilMs.get()) {
            return Result.fail(Status.ERROR, "Circuit breaker open — fast fallback", 0L);
        }

        long startNs = System.nanoTime();
        try {
            String systemWithSchema = buildSystemWithSchema(request.systemPrompt(), request.jsonSchema());
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", properties.getModel());
            body.put("max_tokens", properties.getMaxTokens());
            body.put("temperature", 0.0);
            body.put("stream", false);
            if (properties.getReasoningEffort() != null && !properties.getReasoningEffort().isBlank()) {
                body.put("reasoning_effort", properties.getReasoningEffort().trim());
            }
            body.put("response_format", Map.of("type", "json_object"));
            body.put("messages", List.of(
                    Map.of("role", "system", "content", systemWithSchema),
                    Map.of("role", "user", "content", request.userMessage())
            ));

            String jsonBody = objectMapper.writeValueAsString(body);
            URI endpoint = URI.create(properties.getBaseUrl());
            HttpRequest httpReq = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofMillis(properties.getTimeoutMs()))
                    .header("Authorization", "Bearer " + properties.getApiKey().trim())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
                try {
                    HttpResponse<String> resp = sendRequest(httpReq);
                    long latencyMs = (System.nanoTime() - startNs) / 1_000_000L;

                    if (isTransientStatus(resp.statusCode()) && attempt < MAX_ATTEMPTS) {
                        log.warn("DeepSeek transient status {} (attempt {}/{}), retrying after {}ms",
                                resp.statusCode(), attempt, MAX_ATTEMPTS, RETRY_BACKOFF_MS);
                        sleepBackoff();
                        continue;
                    }
                    if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                        recordFailure();
                        log.warn("DeepSeek API status {} in {} ms", resp.statusCode(), latencyMs);
                        return Result.fail(Status.ERROR, "HTTP " + resp.statusCode(), latencyMs);
                    }

                    JsonNode root = objectMapper.readTree(resp.body());
                    int inTokens = root.path("usage").path("prompt_tokens").asInt(0);
                    int outTokens = root.path("usage").path("completion_tokens").asInt(0);

                    String text = root.path("choices").path(0).path("message").path("content").asText(null);
                    String cleanedJson = stripCodeFence(text);
                    if (cleanedJson == null || cleanedJson.isBlank()) {
                        return new Result<>(Status.INVALID_JSON, null, inTokens, outTokens, latencyMs, "Empty content");
                    }

                    T parsed = objectMapper.readValue(cleanedJson, responseType);
                    recordSuccess();
                    return Result.ok(parsed, inTokens, outTokens, latencyMs);
                } catch (HttpTimeoutException ex) {
                    if (attempt < MAX_ATTEMPTS) {
                        log.warn("DeepSeek timeout (attempt {}/{}), retrying", attempt, MAX_ATTEMPTS);
                        sleepBackoff();
                        continue;
                    }
                    recordFailure();
                    long latencyMs = (System.nanoTime() - startNs) / 1_000_000L;
                    return Result.fail(Status.TIMEOUT, "LLM timeout after " + latencyMs + "ms", latencyMs);
                }
            }
            recordFailure();
            long latencyMs = (System.nanoTime() - startNs) / 1_000_000L;
            return Result.fail(Status.ERROR, "Exhausted DeepSeek retry attempts", latencyMs);
        } catch (JsonProcessingException ex) {
            long latencyMs = (System.nanoTime() - startNs) / 1_000_000L;
            return Result.fail(Status.INVALID_JSON, ex.getOriginalMessage(), latencyMs);
        } catch (Exception ex) {
            recordFailure();
            long latencyMs = (System.nanoTime() - startNs) / 1_000_000L;
            log.warn("DeepSeek call error: {}", ex.getMessage());
            return Result.fail(Status.ERROR, ex.getMessage(), latencyMs);
        }
    }

    protected HttpResponse<String> sendRequest(HttpRequest httpReq) throws Exception {
        return httpClient.send(httpReq, HttpResponse.BodyHandlers.ofString());
    }

    boolean isCircuitOpen() {
        return System.currentTimeMillis() < circuitOpenUntilMs.get();
    }

    private String buildSystemWithSchema(String systemPrompt, Map<String, Object> schema) throws JsonProcessingException {
        if (schema == null || schema.isEmpty()) {
            return systemPrompt;
        }
        return systemPrompt + "\n\nTrả về DUY NHẤT một JSON object hợp lệ (không markdown, không giải thích thêm) tuân theo JSON Schema sau:\n"
                + objectMapper.writeValueAsString(schema);
    }

    private String stripCodeFence(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        if (t.startsWith("```")) {
            t = t.replaceFirst("^```(?:json)?\\s*", "");
            t = t.replaceFirst("\\s*```$", "");
        }
        return t.trim();
    }

    private boolean isTransientStatus(int status) {
        return status == 429 || status == 502 || status == 503 || status == 529;
    }

    private void recordSuccess() {
        consecutiveFailures.set(0);
        circuitOpenUntilMs.set(0L);
    }

    private void recordFailure() {
        if (consecutiveFailures.incrementAndGet() >= CIRCUIT_FAILURE_THRESHOLD) {
            circuitOpenUntilMs.set(System.currentTimeMillis() + CIRCUIT_OPEN_MS);
            log.warn("DeepSeek circuit breaker OPEN for {}ms after {} consecutive failures",
                    CIRCUIT_OPEN_MS, consecutiveFailures.get());
        }
    }

    private void sleepBackoff() {
        try {
            Thread.sleep(RETRY_BACKOFF_MS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}

