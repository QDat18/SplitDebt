/**
 * Trách nhiệm file: Cung cấp các HTTP endpoint của User Controller, nhận request đã xác thực và chuyển xử lý xuống tầng nghiệp vụ.
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.dto.UserDto;
import com.splitdebt.api.dto.consent.ConsentStatusDto;
import com.splitdebt.api.dto.consent.ConsentUpdateRequest;
import com.splitdebt.api.dto.privacy.DataExportDto;
import com.splitdebt.api.dto.privacy.DeletionRequest;
import com.splitdebt.api.dto.request.UpdateProfileRequest;
import com.splitdebt.api.dto.response.UserActivityLogDto;
import com.splitdebt.api.entity.Settlement;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.repository.ExpenseRepository;
import com.splitdebt.api.repository.SettlementRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.AccountDeletionService;
import com.splitdebt.api.service.ConsentService;
import com.splitdebt.api.service.DataExportService;
import com.splitdebt.api.service.SupabaseStorageService;
import com.splitdebt.api.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "6. Users", description = "Các API thông tin người dùng")
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserRepository userRepository;
    private final SupabaseStorageService supabaseStorageService;
    private final UserService userService;
    private final ConsentService consentService;
    private final DataExportService dataExportService;
    private final AccountDeletionService accountDeletionService;
    private final SettlementRepository settlementRepository;
    private final ExpenseRepository expenseRepository;

    @Operation(summary = "Lấy huy hiệu uy tín tích cực của người dùng")
    @GetMapping("/me/badges")
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMyBadges() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));
        Long userId = user.getId();

        List<Settlement> confirmedDebts = settlementRepository.findByDebtorIdOrCreditorId(userId, userId)
                .stream()
                .filter(s -> s.getDebtor() != null
                        && s.getDebtor().getId().equals(userId)
                        && s.getStatus() == SettlementStatus.CONFIRMED)
                .toList();

        int confirmedPaymentsCount = confirmedDebts.size();
        double totalHours = 0.0;
        int measuredCount = 0;
        for (Settlement s : confirmedDebts) {
            LocalDateTime start = s.getRequestedAt();
            LocalDateTime end = s.getPaidAt() != null ? s.getPaidAt() : s.getConfirmedAt();
            if (start != null && end != null) {
                double hours = Math.max(0.0, Duration.between(start, end).toMinutes() / 60.0);
                totalHours += hours;
                measuredCount++;
            }
        }
        double avgPaymentHours = measuredCount > 0
                ? Math.round((totalHours / measuredCount) * 10.0) / 10.0
                : 0.0;

        int expensesPaidCount = expenseRepository.findByPayerId(userId).size();

        List<Map<String, String>> badges = new ArrayList<>();
        if (confirmedPaymentsCount >= 1 && avgPaymentHours <= 24.0) {
            badges.add(Map.of(
                    "code", "FAST_PAYER",
                    "title", "Tất toán siêu tốc",
                    "description", "Trung bình trả nợ trong vòng 24h",
                    "icon", "bolt"
            ));
        }
        if (confirmedPaymentsCount >= 3) {
            badges.add(Map.of(
                    "code", "RELIABLE_PAYER",
                    "title", "Người trả đúng hẹn",
                    "description", "Đã hoàn tất " + confirmedPaymentsCount + " khoản thanh toán",
                    "icon", "verified"
            ));
        }
        if (expensesPaidCount >= 3) {
            badges.add(Map.of(
                    "code", "GROUP_ATM",
                    "title", "Cây ATM của nhóm",
                    "description", "Đã đứng ra thanh toán " + expensesPaidCount + " khoản chi",
                    "icon", "wallet"
            ));
        }
        if (badges.isEmpty()) {
            badges.add(Map.of(
                    "code", "ACTIVE_MEMBER",
                    "title", "Thành viên tích cực",
                    "description", "Minh bạch & sòng phẳng cùng SplitDebt",
                    "icon", "star"
            ));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("confirmedPaymentsCount", confirmedPaymentsCount);
        data.put("avgPaymentHours", avgPaymentHours);
        data.put("expensesPaidCount", expensesPaidCount);
        data.put("badges", badges);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    @Operation(summary = "Lấy thông tin người dùng đang đăng nhập", description = "Dựa trên JWT Token để lấy thông tin cá nhân của user.")
    @GetMapping("/me")
    public ResponseEntity<UserDto> getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String email = authentication.getName();
        return ResponseEntity.ok(userService.getCurrentUser(email));
    }

    @Operation(summary = "Cập nhật đồng ý điều khoản và chính sách", description = "Ghi thêm bản ghi đồng ý mới và trả về trạng thái đồng ý hiện tại.")
    @PostMapping("/me/consents")
    public ResponseEntity<ConsentStatusDto> updateConsents(@RequestBody ConsentUpdateRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));
        return ResponseEntity.ok(consentService.update(user.getId(), request));
    }

    @Operation(summary = "Xuất dữ liệu cá nhân", description = "Trả về toàn bộ dữ liệu cá nhân của người dùng đang đăng nhập.")
    @GetMapping("/me/data-export")
    public ResponseEntity<ApiResponse<DataExportDto>> exportMyData() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));
        return ResponseEntity.ok(ApiResponse.ok(dataExportService.export(user.getId())));
    }

    @Operation(summary = "Xoá tài khoản", description = "Kiểm tra mật khẩu, công nợ, ẩn danh hoá dữ liệu cá nhân và trả về 204.")
    @PostMapping("/me/deletion")
    public ResponseEntity<Void> deleteMyAccount(@RequestBody DeletionRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));
        accountDeletionService.deleteAccount(user.getId(), request != null ? request.getPassword() : null);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Cập nhật thông tin cá nhân", description = "Cập nhật họ tên, số điện thoại và tự động lưu nhật ký hoạt động.")
    @PutMapping("/me")
    public ResponseEntity<UserDto> updateProfile(@Valid @RequestBody UpdateProfileRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String email = authentication.getName();
        return ResponseEntity.ok(userService.updateProfile(email, request));
    }

    @Operation(summary = "Lấy nhật ký hoạt động của người dùng", description = "Trả về danh sách lịch sử các thay đổi thông tin cá nhân.")
    @GetMapping("/me/logs")
    public ResponseEntity<List<UserActivityLogDto>> getUserLogs() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String email = authentication.getName();
        return ResponseEntity.ok(userService.getUserLogs(email));
    }

    @Operation(summary = "Cập nhật ảnh đại diện người dùng", description = "Tải file ảnh lên Supabase Storage và cập nhật avatar_url cho user.")
    @PostMapping(value = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UserDto> uploadAvatar(@RequestParam("file") MultipartFile file) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String email = authentication.getName();

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User not found"));

        String oldAvatar = user.getAvatarUrl();
        String avatarUrl = supabaseStorageService.uploadAvatar(user.getId(), file);

        user.setAvatarUrl(avatarUrl);
        userRepository.save(user);

        // Ghi nhận vào nhật ký tài khoản
        userService.logActivity(user.getId(), "UPDATE_AVATAR", "Đổi ảnh đại diện mới", oldAvatar, avatarUrl);

        UserDto userDto = UserDto.builder()
                .id(user.getId())
                .fullName(user.getFullName())
                .email(user.getEmail())
                .phone(user.getPhone())
                .avatarUrl(user.getAvatarUrl())
                .build();

        return ResponseEntity.ok(userDto);
    }
}
