package com.splitdebt.api.service.llm;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class ReceiptLlmParser {

    private static final Map<String, Object> RECEIPT_SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "storeName", Map.of("type", List.of("string", "null")),
                    "items", Map.of(
                            "type", "array",
                            "items", Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "name", Map.of("type", "string"),
                                            "quantity", Map.of("type", "number"),
                                            "unitPrice", Map.of("type", "number"),
                                            "lineTotal", Map.of("type", "number")
                                    ),
                                    "required", List.of("name", "quantity", "unitPrice", "lineTotal"),
                                    "additionalProperties", false
                            )
                    ),
                    "discount", Map.of("type", "number"),
                    "vat", Map.of("type", "number"),
                    "total", Map.of("type", "number")
            ),
            "required", List.of("storeName", "items", "discount", "vat", "total"),
            "additionalProperties", false
    );

    private static final String SYSTEM_PROMPT = """
            Bạn là bộ trích xuất hóa đơn tiếng Việt cho ứng dụng SplitDebt.
            Nhiệm vụ: đọc đoạn text OCR từ hóa đơn ăn uống/siêu thị/GrabFood và trả về JSON theo schema.
            Quy tắc:
            - Chỉ trích xuất các món hàng/dịch vụ thực tế có trong text OCR; KHÔNG tự bịa món.
            - Text OCR từ ML Kit có thể bị mất dấu hoặc lỗi dấu tiếng Việt (vd "Pho tai lan", "Tông công"): hãy khôi phục dấu tiếng Việt tự nhiên, gọn gàng cho tên món và tên quán.
            - TUYỆT ĐỐI KHÔNG đưa các dòng mã số/thông tin phụ (Số HĐ, Mã đơn, Order, Bill, Bàn, POS, SĐT, MST, số bắt đầu bằng 00...) hoặc các dòng tổng kết (Tạm tính, Tổng cộng, Thành tiền, Thanh toán, Tiền khách đưa, Tiền thừa) vào mảng items.
            - Tất cả số tiền là VND nguyên dương. Nếu dòng chỉ có thành tiền mà không ghi số lượng, đặt quantity = 1, unitPrice = lineTotal.
            """;

    private final LlmClient llmClient;
    private final LlmProperties properties;
    private final LlmRateLimiter rateLimiter;
    private final LlmSafetyGuardrail guardrail;
    private final Map<String, ReceiptParseDto> cache = new ConcurrentHashMap<>();

    public Optional<ReceiptParseDto> parse(Long userId, String rawOcrText) {
        if (!properties.isEnabled()) {
            return Optional.empty();
        }
        String safeOcr = guardrail.redactReceiptOcrText(rawOcrText, properties.getMaxReceiptInputChars());
        if (safeOcr.isBlank()) {
            return Optional.empty();
        }
        String hash = sha256(safeOcr);
        ReceiptParseDto cached = cache.get(hash);
        if (cached != null) {
            return Optional.of(cached);
        }
        if (!rateLimiter.allowUserReceiptCall(userId)) {
            rateLimiter.record(null, userId, "RECEIPT", properties.getModel(), 0, 0, 0, "RATE_LIMITED");
            return Optional.empty();
        }

        LlmClient.Result<ReceiptParseDto> res = llmClient.extractJson(
                new LlmClient.Request("RECEIPT", null, userId, SYSTEM_PROMPT, safeOcr, RECEIPT_SCHEMA),
                ReceiptParseDto.class
        );
        if (res.status() != LlmClient.Status.DISABLED) {
            rateLimiter.record(
                    null,
                    userId,
                    "RECEIPT",
                    properties.getModel(),
                    res.inputTokens(),
                    res.outputTokens(),
                    res.latencyMs(),
                    res.isOk() ? "OK" : res.status().name()
            );
        }
        if (!res.isOk()) {
            return Optional.empty();
        }

        ReceiptParseDto validated = guardrail.validateAndFlagReceipt(res.data());
        if (cache.size() < 200) {
            cache.put(hash, validated);
        }
        return Optional.of(validated);
    }

    private String sha256(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            return Integer.toHexString(input.hashCode());
        }
    }
}

