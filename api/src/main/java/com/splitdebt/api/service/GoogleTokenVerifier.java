/**
 * Trách nhiệm file: Xác thực Firebase/Google ID Token gửi từ client để đăng nhập bằng tài khoản Google.
 */

package com.splitdebt.api.service;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseToken;
import org.springframework.stereotype.Service;

@Service
public class GoogleTokenVerifier {

    public record GoogleUserInfo(String email, String fullName, String avatarUrl, boolean emailVerified) {}

    public GoogleUserInfo verify(String idToken) {
        if (idToken == null || idToken.isBlank()) {
            throw new IllegalArgumentException("Thiếu Google ID Token");
        }
        if (FirebaseApp.getApps().isEmpty()) {
            throw new IllegalStateException("Firebase Admin chưa được khởi tạo trên máy chủ");
        }
        try {
            FirebaseToken decoded = FirebaseAuth.getInstance().verifyIdToken(idToken.trim());
            String email = decoded.getEmail();
            if (email == null || email.isBlank()) {
                throw new IllegalArgumentException("Tài khoản Google không cung cấp email");
            }
            return new GoogleUserInfo(
                    email,
                    decoded.getName(),
                    decoded.getPicture(),
                    decoded.isEmailVerified()
            );
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Token Google không hợp lệ hoặc đã hết hạn");
        }
    }
}

