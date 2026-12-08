package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.dto.chat.BotActionDto;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.bot.BotActionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

/**
 * Trách nhiệm file: API cho các nút trên thẻ bot.
 * Chỉ người gõ lệnh mới xác nhận / huỷ / hoàn tác được hành động của mình.
 */
@RestController
@RequestMapping("/api/groups/{groupId}/bot/actions/{actionId}")
@RequiredArgsConstructor
@Tag(name = "Group Chat Bot", description = "Xác nhận, huỷ, hoàn tác hành động do bot đề xuất")
public class BotActionController {

    private final BotActionService botActionService;
    private final UserRepository userRepository;

    private Long currentUserId() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"))
                .getId();
    }

    @PostMapping("/confirm")
    @Operation(summary = "Xác nhận hành động bot đề xuất (tạo khoản chi, ghi quỹ...)")
    public ResponseEntity<ApiResponse<BotActionDto>> confirm(@PathVariable Long groupId, @PathVariable Long actionId) {
        return ResponseEntity.ok(ApiResponse.ok("Đã thực hiện",
                botActionService.confirm(groupId, actionId, currentUserId())));
    }

    @PostMapping("/cancel")
    @Operation(summary = "Huỷ đề xuất của bot")
    public ResponseEntity<ApiResponse<BotActionDto>> cancel(@PathVariable Long groupId, @PathVariable Long actionId) {
        return ResponseEntity.ok(ApiResponse.ok("Đã huỷ",
                botActionService.cancel(groupId, actionId, currentUserId())));
    }

    @PostMapping("/undo")
    @Operation(summary = "Hoàn tác việc đã làm qua bot (trong 10 phút)")
    public ResponseEntity<ApiResponse<BotActionDto>> undo(@PathVariable Long groupId, @PathVariable Long actionId) {
        return ResponseEntity.ok(ApiResponse.ok("Đã hoàn tác",
                botActionService.undo(groupId, actionId, currentUserId())));
    }
}
