/**
 * Trách nhiệm file: Cung cấp các HTTP endpoint của Auth Controller, nhận request đã xác thực và chuyển xử lý xuống tầng nghiệp vụ.
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.dto.AuthResponse;
import com.splitdebt.api.dto.ForgotPasswordRequest;
import com.splitdebt.api.dto.GoogleLoginRequest;
import com.splitdebt.api.dto.LoginRequest;
import com.splitdebt.api.dto.RegisterRequest;
import com.splitdebt.api.dto.ResetPasswordRequest;
import com.splitdebt.api.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "1. Authentication", description = "Các API xác thực tài khoản (Đăng ký, Đăng nhập, Lấy JWT Token)")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Operation(summary = "Đăng ký tài khoản mới", description = "Tạo tài khoản mới với email và mật khẩu, trả về JWT Token.")
    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthResponse>> register(@RequestBody RegisterRequest request) {
        return ResponseEntity.ok(ApiResponse.success(authService.register(request), "Dang ky thanh cong"));
    }

    @Operation(summary = "Đăng nhập", description = "Xác thực tài khoản và trả về JWT Token dùng cho header Authorization.")
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@RequestBody LoginRequest request) {
        return ResponseEntity.ok(ApiResponse.success(authService.login(request), "Dang nhap thanh cong"));
    }

    @Operation(summary = "Đăng nhập bằng Google", description = "Xác thực Firebase/Google ID Token và trả về JWT Token của SplitDebt.")
    @PostMapping("/google")
    public ResponseEntity<ApiResponse<AuthResponse>> loginWithGoogle(@RequestBody GoogleLoginRequest request) {
        return ResponseEntity.ok(ApiResponse.success(authService.loginWithGoogle(request), "Đăng nhập Google thành công"));
    }

    @Operation(summary = "Quên mật khẩu", description = "Gửi mã OTP 6 số đặt lại mật khẩu về email đăng ký.")
    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<Map<String, Object>>> forgotPassword(@RequestBody ForgotPasswordRequest request) {
        Map<String, Object> result = authService.forgotPassword(request);
        return ResponseEntity.ok(ApiResponse.success(result, String.valueOf(result.get("message"))));
    }

    @Operation(summary = "Đặt lại mật khẩu", description = "Xác nhận mã OTP 6 số và cập nhật mật khẩu mới.")
    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<Void>> resetPassword(@RequestBody ResetPasswordRequest request) {
        authService.resetPassword(request);
        return ResponseEntity.ok(ApiResponse.ok("Đặt lại mật khẩu thành công. Vui lòng đăng nhập lại.", null));
    }
}
