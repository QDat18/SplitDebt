/**
 * Trách nhiệm file: Định nghĩa hoặc thực thi nghiệp vụ Auth Service dùng chung cho các controller backend.
 */

package com.splitdebt.api.service;

import com.splitdebt.api.dto.AuthResponse;
import com.splitdebt.api.dto.ForgotPasswordRequest;
import com.splitdebt.api.dto.GoogleLoginRequest;
import com.splitdebt.api.dto.LoginRequest;
import com.splitdebt.api.dto.RegisterRequest;
import com.splitdebt.api.dto.ResetPasswordRequest;
import com.splitdebt.api.entity.PasswordResetToken;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.repository.PasswordResetTokenRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.security.JwtUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$",
            Pattern.CASE_INSENSITIVE);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;
    private final ConsentService consentService;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final EmailService emailService;
    private final GoogleTokenVerifier googleTokenVerifier;

    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${app.mail.dev-otp-preview:false}")
    private boolean devOtpPreview;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        validateRegistration(request);
        String email = normalizeEmail(request.getEmail());
        if (com.splitdebt.api.service.bot.BotMessenger.BOT_EMAIL.equalsIgnoreCase(email)) {
            // Email dành riêng cho SplitDebt Bot, không cho người dùng đăng ký để mạo danh bot.
            throw new IllegalArgumentException("Email này không dùng để đăng ký được");
        }
        if (userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException("Email is already in use");
        }

        User user = new User();
        user.setFullName(request.getFullName().trim());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        
        user = userRepository.save(user);
        consentService.recordRegistration(user, request.getConsents(), request.getPlatform(), request.getAppVersion());

        String token = jwtUtils.generateJwtToken(user.getEmail());
        return new AuthResponse(token);
    }

    public AuthResponse login(LoginRequest request) {
        if (request == null || request.getPassword() == null || request.getPassword().isEmpty()) {
            throw new IllegalArgumentException("Invalid email or password");
        }
        String email = normalizeEmail(request.getEmail());
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("Invalid email or password"));

        if (user.getDeletedAt() != null || !passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Invalid email or password");
        }

        String token = jwtUtils.generateJwtToken(user.getEmail());
        return new AuthResponse(token);
    }

    @Transactional
    public AuthResponse loginWithGoogle(GoogleLoginRequest request) {
        GoogleTokenVerifier.GoogleUserInfo info = googleTokenVerifier.verify(
                request != null ? request.getIdToken() : null
        );
        String email = normalizeEmail(info.email());
        Optional<User> existing = userRepository.findByEmail(email);

        User user;
        if (existing.isPresent()) {
            user = existing.get();
            if (user.getDeletedAt() != null) {
                throw new IllegalArgumentException("Tài khoản này đã bị xoá");
            }
            if ((user.getAvatarUrl() == null || user.getAvatarUrl().isBlank())
                    && info.avatarUrl() != null && !info.avatarUrl().isBlank()) {
                user.setAvatarUrl(info.avatarUrl());
                user = userRepository.save(user);
            }
        } else {
            String rawName = info.fullName() != null && !info.fullName().isBlank()
                    ? info.fullName().trim()
                    : email.substring(0, email.indexOf('@'));
            if (rawName.length() > 100) {
                rawName = rawName.substring(0, 100);
            }
            user = userRepository.save(User.builder()
                    .fullName(rawName)
                    .email(email)
                    .avatarUrl(info.avatarUrl())
                    .passwordHash(passwordEncoder.encode(UUID.randomUUID().toString()))
                    .guest(false)
                    .build());
        }

        String token = jwtUtils.generateJwtToken(user.getEmail());
        return new AuthResponse(token);
    }

    @Transactional
    public Map<String, Object> forgotPassword(ForgotPasswordRequest request) {
        String email = normalizeEmail(request != null ? request.getEmail() : null);
        Optional<User> opt = userRepository.findByEmail(email);

        if (opt.isPresent()) {
            User user = opt.get();
            if (user.getDeletedAt() == null && !Boolean.TRUE.equals(user.getGuest())) {
                List<PasswordResetToken> activeTokens = passwordResetTokenRepository.findByUserIdAndUsedFalse(user.getId());
                for (PasswordResetToken old : activeTokens) {
                    old.setUsed(true);
                }
                if (!activeTokens.isEmpty()) {
                    passwordResetTokenRepository.saveAll(activeTokens);
                }

                String otp = String.format("%06d", secureRandom.nextInt(1_000_000));
                passwordResetTokenRepository.save(PasswordResetToken.builder()
                        .user(user)
                        .otpHash(passwordEncoder.encode(otp))
                        .expiresAt(LocalDateTime.now().plusMinutes(15))
                        .used(false)
                        .attempts(0)
                        .build());

                boolean emailSent = emailService.sendPasswordResetOtp(user.getEmail(), user.getFullName(), otp);
                if (!emailSent && devOtpPreview) {
                    return Map.of(
                            "sent", false,
                            "devOtp", otp,
                            "message", "SMTP chưa cấu hình. Dùng mã OTP thử nghiệm bên dưới."
                    );
                }
            }
        }

        return Map.of(
                "sent", true,
                "message", "Nếu email tồn tại trong hệ thống, mã OTP 6 số đã được gửi tới hộp thư của bạn."
        );
    }

    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public void resetPassword(ResetPasswordRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Thông tin đặt lại mật khẩu không được để trống");
        }
        String email = normalizeEmail(request.getEmail());
        String otp = request.getOtp() != null ? request.getOtp().trim() : "";
        if (!otp.matches("^\\d{6}$")) {
            throw new IllegalArgumentException("Mã OTP phải gồm đúng 6 chữ số");
        }
        String newPassword = request.getNewPassword();
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 72) {
            throw new IllegalArgumentException("Mật khẩu mới phải có từ 8 đến 72 ký tự");
        }

        User user = userRepository.findByEmail(email)
                .filter(u -> u.getDeletedAt() == null && !Boolean.TRUE.equals(u.getGuest()))
                .orElseThrow(() -> new IllegalArgumentException("Mã OTP không hợp lệ hoặc đã hết hạn"));

        PasswordResetToken resetToken = passwordResetTokenRepository
                .findTopByUserIdAndUsedFalseOrderByIdDesc(user.getId())
                .orElseThrow(() -> new IllegalArgumentException("Mã OTP không hợp lệ hoặc đã hết hạn"));

        if (resetToken.getExpiresAt().isBefore(LocalDateTime.now())) {
            resetToken.setUsed(true);
            passwordResetTokenRepository.save(resetToken);
            throw new IllegalArgumentException("Mã OTP đã hết hạn. Vui lòng yêu cầu mã mới.");
        }

        int attempts = resetToken.getAttempts() != null ? resetToken.getAttempts() : 0;
        if (attempts >= 5) {
            resetToken.setUsed(true);
            passwordResetTokenRepository.save(resetToken);
            throw new IllegalArgumentException("Bạn đã nhập sai OTP quá 5 lần. Vui lòng yêu cầu mã mới.");
        }

        if (!passwordEncoder.matches(otp, resetToken.getOtpHash())) {
            resetToken.setAttempts(attempts + 1);
            passwordResetTokenRepository.save(resetToken);
            throw new IllegalArgumentException("Mã OTP không chính xác");
        }

        resetToken.setUsed(true);
        passwordResetTokenRepository.save(resetToken);

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    private void validateRegistration(RegisterRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Dữ liệu đăng ký không được để trống");
        }
        String fullName = request.getFullName() == null ? "" : request.getFullName().trim();
        if (fullName.length() < 2 || fullName.length() > 100) {
            throw new IllegalArgumentException("Họ tên phải có từ 2 đến 100 ký tự");
        }
        normalizeEmail(request.getEmail());
        if (request.getPassword() == null
                || request.getPassword().length() < 8
                || request.getPassword().length() > 72) {
            throw new IllegalArgumentException("Mật khẩu phải có từ 8 đến 72 ký tự");
        }
    }

    private String normalizeEmail(String rawEmail) {
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 254 || !EMAIL_PATTERN.matcher(email).matches()) {
            throw new IllegalArgumentException("Email không hợp lệ");
        }
        return email;
    }
}
