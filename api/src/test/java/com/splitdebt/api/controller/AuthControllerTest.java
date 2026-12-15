/**
 * Trách nhiệm file: Kiểm thử hành vi của Auth Controller Test, bao gồm các trường hợp thành công và biên quan trọng.
 */

package com.splitdebt.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.ForgotPasswordRequest;
import com.splitdebt.api.dto.GoogleLoginRequest;
import com.splitdebt.api.dto.LoginRequest;
import com.splitdebt.api.dto.RegisterRequest;
import com.splitdebt.api.dto.ResetPasswordRequest;
import com.splitdebt.api.dto.consent.RegisterConsentsDto;
import com.splitdebt.api.entity.PasswordResetToken;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.repository.PasswordResetTokenRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.GoogleTokenVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LegalProperties legalProperties;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockBean
    private GoogleTokenVerifier googleTokenVerifier;

    @Test
    void register_success() throws Exception {
        RegisterRequest req = new RegisterRequest();
        req.setFullName("Test User");
        req.setEmail("test" + System.currentTimeMillis() + "@test.com");
        req.setPassword("Password123!");
        req.setConsents(new RegisterConsentsDto(
                legalProperties.getTermsVersion(),
                legalProperties.getPrivacyVersion(),
                true
        ));
        req.setPlatform("android");
        req.setAppVersion("1.0.0");
        
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.data.token").exists());
    }

    @Test
    void register_badRequest() throws Exception {
        RegisterRequest req = new RegisterRequest(); // missing fields
        
        // This might return 400 or 500 depending on how validation is implemented.
        // Usually handled by MethodArgumentNotValidException or DB ConstraintViolation
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }
    
    @Test
    void login_unauthorized() throws Exception {
        LoginRequest req = new LoginRequest();
        req.setEmail("nonexistent@test.com");
        req.setPassword("wrongpassword");
        
        // Auth failure should map to 401 ideally or 400 depending on service
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isBadRequest()); // usually BadCredentialsException -> 400 or 401
    }

    @Test
    void forgotAndResetPassword_lifecycle() throws Exception {
        String email = "reset" + System.currentTimeMillis() + "@test.com";
        RegisterRequest reg = new RegisterRequest();
        reg.setFullName("Reset User");
        reg.setEmail(email);
        reg.setPassword("OldPass123!");
        reg.setConsents(new RegisterConsentsDto(
                legalProperties.getTermsVersion(),
                legalProperties.getPrivacyVersion(),
                true
        ));
        reg.setPlatform("android");
        reg.setAppVersion("1.0.0");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reg)))
                .andExpect(status().isOk());

        ForgotPasswordRequest forgotReq = new ForgotPasswordRequest();
        forgotReq.setEmail(email);
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(forgotReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200));

        User user = userRepository.findByEmail(email).orElseThrow();
        PasswordResetToken savedToken = passwordResetTokenRepository
                .findTopByUserIdAndUsedFalseOrderByIdDesc(user.getId())
                .orElseThrow();
        assertTrue(savedToken.getExpiresAt().isAfter(LocalDateTime.now()));

        // Replace hash with a known OTP for deterministic verification
        savedToken.setOtpHash(passwordEncoder.encode("654321"));
        passwordResetTokenRepository.save(savedToken);

        ResetPasswordRequest badOtpReq = new ResetPasswordRequest();
        badOtpReq.setEmail(email);
        badOtpReq.setOtp("000000");
        badOtpReq.setNewPassword("NewPass123!");
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badOtpReq)))
                .andExpect(status().isBadRequest());

        PasswordResetToken afterBadAttempt = passwordResetTokenRepository
                .findById(savedToken.getId())
                .orElseThrow();
        assertEquals(1, afterBadAttempt.getAttempts());

        ResetPasswordRequest okReq = new ResetPasswordRequest();
        okReq.setEmail(email);
        okReq.setOtp("654321");
        okReq.setNewPassword("NewPass123!");
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(okReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200));

        LoginRequest loginReq = new LoginRequest();
        loginReq.setEmail(email);
        loginReq.setPassword("NewPass123!");
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").exists());
    }

    @Test
    void googleLogin_createsUserAndReturnsJwt() throws Exception {
        String googleEmail = "guser" + System.currentTimeMillis() + "@gmail.com";
        when(googleTokenVerifier.verify("valid-google-token"))
                .thenReturn(new GoogleTokenVerifier.GoogleUserInfo(
                        googleEmail,
                        "Google User",
                        "https://example.com/avatar.png",
                        true
                ));

        GoogleLoginRequest req = new GoogleLoginRequest();
        req.setIdToken("valid-google-token");

        mockMvc.perform(post("/api/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.data.token").exists());

        assertTrue(userRepository.existsByEmail(googleEmail));
    }

    @Test
    void resetPassword_locksTokenAfterFiveWrongAttempts() throws Exception {
        String email = "lock" + System.currentTimeMillis() + "@test.com";
        RegisterRequest reg = new RegisterRequest();
        reg.setFullName("Lock User");
        reg.setEmail(email);
        reg.setPassword("OldPass123!");
        reg.setConsents(new RegisterConsentsDto(
                legalProperties.getTermsVersion(),
                legalProperties.getPrivacyVersion(),
                true
        ));
        reg.setPlatform("android");
        reg.setAppVersion("1.0.0");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reg)))
                .andExpect(status().isOk());

        ForgotPasswordRequest forgotReq = new ForgotPasswordRequest();
        forgotReq.setEmail(email);
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(forgotReq)))
                .andExpect(status().isOk());

        User user = userRepository.findByEmail(email).orElseThrow();
        PasswordResetToken savedToken = passwordResetTokenRepository
                .findTopByUserIdAndUsedFalseOrderByIdDesc(user.getId())
                .orElseThrow();
        savedToken.setOtpHash(passwordEncoder.encode("654321"));
        passwordResetTokenRepository.save(savedToken);

        for (int i = 0; i < 5; i++) {
            ResetPasswordRequest badReq = new ResetPasswordRequest();
            badReq.setEmail(email);
            badReq.setOtp("000000");
            badReq.setNewPassword("NewPass123!");
            mockMvc.perform(post("/api/auth/reset-password")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(badReq)))
                    .andExpect(status().isBadRequest());
        }

        PasswordResetToken afterFiveWrong = passwordResetTokenRepository
                .findById(savedToken.getId())
                .orElseThrow();
        assertEquals(5, afterFiveWrong.getAttempts());

        // Attempt 6 with the correct OTP must now lock the token and fail with 400
        ResetPasswordRequest correctOtpTooLate = new ResetPasswordRequest();
        correctOtpTooLate.setEmail(email);
        correctOtpTooLate.setOtp("654321");
        correctOtpTooLate.setNewPassword("NewPass123!");
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(correctOtpTooLate)))
                .andExpect(status().isBadRequest());

        PasswordResetToken locked = passwordResetTokenRepository
                .findById(savedToken.getId())
                .orElseThrow();
        assertTrue(Boolean.TRUE.equals(locked.getUsed()));
    }
}
