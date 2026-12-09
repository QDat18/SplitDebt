package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.llm.ReceiptLlmParser;
import com.splitdebt.api.service.llm.ReceiptParseDto;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

@Tag(name = "10. Receipts AI", description = "Tách món hóa đơn từ văn bản OCR bằng LLM")
@RestController
@RequestMapping("/api/receipts")
@RequiredArgsConstructor
public class ReceiptController {

    private final ReceiptLlmParser receiptLlmParser;
    private final UserRepository userRepository;

    private Long currentUserId() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"))
                .getId();
    }

    @PostMapping("/parse")
    public ResponseEntity<ApiResponse<ReceiptParseDto>> parseReceipt(@RequestBody ParseReceiptRequest request) {
        if (request == null || request.getOcrText() == null || request.getOcrText().isBlank()) {
            throw new IllegalArgumentException("Nội dung OCR hóa đơn không được để trống");
        }
        Long uid = currentUserId();
        Optional<ReceiptParseDto> parsed = receiptLlmParser.parse(uid, request.getOcrText());
        if (parsed.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.ok("AI chưa kích hoạt hoặc quá hạn mức; dùng bộ tách theo luật", null));
        }
        return ResponseEntity.ok(ApiResponse.ok("Tách món bằng AI thành công", parsed.get()));
    }

    @Data
    public static class ParseReceiptRequest {
        private String ocrText;
    }
}

