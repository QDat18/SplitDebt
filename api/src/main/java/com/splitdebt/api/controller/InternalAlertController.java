package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.service.alert.AlertProperties;
import com.splitdebt.api.service.alert.GroupAlertService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Trách nhiệm file: Endpoint nội bộ để GitHub Actions cron "đánh thức" server và chạy trợ lý cảnh báo.
 * Không dùng JWT; xác thực bằng header X-Cron-Secret so sánh thời gian hằng (MessageDigest.isEqual).
 * Secret rỗng trên server = endpoint luôn từ chối.
 */
@RestController
@RequestMapping("/api/internal/alerts")
@RequiredArgsConstructor
@Tag(name = "Internal", description = "Endpoint cho cron, không dành cho app")
public class InternalAlertController {

    public static final String HEADER = "X-Cron-Secret";

    private final AlertProperties alertProperties;
    private final GroupAlertService groupAlertService;

    @PostMapping("/run")
    @Operation(summary = "Chạy trợ lý cảnh báo cho mọi nhóm (cần header X-Cron-Secret)")
    public ResponseEntity<ApiResponse<GroupAlertService.RunResult>> run(
            @RequestHeader(value = HEADER, required = false) String secret) {
        if (!matches(alertProperties.getCronSecret(), secret)) {
            return ResponseEntity.status(401).body(ApiResponse.error(401, "Sai hoặc thiếu X-Cron-Secret"));
        }
        GroupAlertService.RunResult r = groupAlertService.runAll(GroupAlertService.TRIGGER_CRON_ENDPOINT);
        return ResponseEntity.ok(ApiResponse.ok("Đã chạy trợ lý cảnh báo", r));
    }

    static boolean matches(String expected, String provided) {
        if (expected == null || expected.isBlank() || provided == null) return false;
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8));
    }
}
