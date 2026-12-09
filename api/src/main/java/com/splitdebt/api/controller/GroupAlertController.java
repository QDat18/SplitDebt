package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.dto.alert.GroupAlertDto;
import com.splitdebt.api.dto.alert.GroupAlertSettingDto;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.alert.AlertProperties;
import com.splitdebt.api.service.alert.GroupAlertService;
import com.splitdebt.api.service.alert.GroupAlertSettingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Trách nhiệm file: API "Trợ lý cảnh báo tự động" cho từng nhóm:
 * xem/sửa cấu hình cảnh báo, xem lịch sử cảnh báo và (khi bật demo) chạy thử luật ngay.
 */
@RestController
@RequestMapping("/api/groups/{groupId}")
@RequiredArgsConstructor
@Tag(name = "Group Alerts", description = "Trợ lý cảnh báo tự động của nhóm")
public class GroupAlertController {

    private final GroupAlertSettingService settingService;
    private final GroupAlertService groupAlertService;
    private final AlertProperties alertProperties;
    private final UserRepository userRepository;

    private Long currentUserId() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"))
                .getId();
    }

    @GetMapping("/alert-settings")
    @Operation(summary = "Xem cấu hình cảnh báo của nhóm (mọi thành viên)")
    public ResponseEntity<ApiResponse<GroupAlertSettingDto>> getSettings(@PathVariable Long groupId) {
        return ResponseEntity.ok(ApiResponse.ok(settingService.get(groupId, currentUserId())));
    }

    @PutMapping("/alert-settings")
    @Operation(summary = "Sửa cấu hình cảnh báo (OWNER/ADMIN)")
    public ResponseEntity<ApiResponse<GroupAlertSettingDto>> updateSettings(@PathVariable Long groupId,
                                                                            @RequestBody GroupAlertSettingDto body) {
        return ResponseEntity.ok(ApiResponse.ok("Đã lưu cấu hình cảnh báo",
                settingService.update(groupId, currentUserId(), body)));
    }

    @GetMapping("/alerts")
    @Operation(summary = "Lịch sử cảnh báo trong N ngày gần nhất (mặc định 30)")
    public ResponseEntity<ApiResponse<List<GroupAlertDto>>> history(@PathVariable Long groupId,
                                                                    @RequestParam(defaultValue = "30") int days) {
        return ResponseEntity.ok(ApiResponse.ok(settingService.history(groupId, currentUserId(), days)));
    }

    @PostMapping("/alerts/preview")
    @Operation(summary = "Chạy thử luật cảnh báo ngay cho nhóm (chỉ OWNER, chỉ khi app.alerts.demo-enabled=true)")
    public ResponseEntity<ApiResponse<List<GroupAlertDto>>> preview(@PathVariable Long groupId) {
        if (!alertProperties.isDemoEnabled()) {
            return ResponseEntity.status(404).body(ApiResponse.error(404, "Chức năng chạy thử đang tắt"));
        }
        Long uid = currentUserId();
        settingService.requireOwner(groupId, uid);
        List<GroupAlertDto> sent = groupAlertService.runForGroup(groupId).stream()
                .map(settingService::toDto)
                .toList();
        return ResponseEntity.ok(ApiResponse.ok("Đã chạy thử, gửi " + sent.size() + " cảnh báo", sent));
    }
}
