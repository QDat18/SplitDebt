# Tiến độ SplitDebt (Receipt OCR)

## Done
- **Nền tảng cốt lõi & Thương hiệu (OCR, Privacy Consent, Group Chat, Android Release, Backend Deploy, Deep Link QR, Midnight Navy UI, Mock JSON Server, VietQR, Ngân sách cá nhân, Quick IOU, Brand Icon `Split S Ribbon`, 5 tính năng ngách & iOS CI):** Hoàn tất.
- **Quên mật khẩu (OTP Email) & Đăng nhập Google:**
  - Backend: Thêm `PasswordResetToken`, `EmailService` (`spring-boot-starter-mail`, fallback log an toàn khi chưa cấu hình SMTP), `GoogleTokenVerifier` (xác thực Firebase ID Token), `POST /api/auth/forgot-password`, `POST /api/auth/reset-password`, `POST /api/auth/google` trong [AuthController.java](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/main/java/com/splitdebt/api/controller/AuthController.java) & [AuthService.java](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/main/java/com/splitdebt/api/service/AuthService.java).
  - Frontend: Thêm `firebase_auth ^4.19.0` + `google_sign_in ^6.2.1`, màn [ForgotPasswordScreen](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/frontend/lib/features/auth/forgot_password_screen.dart), nối nút **Quên mật khẩu?** và **Tiếp tục với Google** trên [LoginScreen](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/frontend/lib/features/auth/login_screen.dart).
- **Kiểm thử sau chỉnh sửa:** `.\mvnw.cmd test` **114/114 PASS**; `flutter analyze --no-fatal-infos --no-fatal-warnings` **0 errors**; `flutter test -j 1` **294 passed, 1 skipped (`holdout`)**.

## In progress
- Chưa kiểm thử thủ công trên máy ảo `Pixel_8a` và chưa chạy `docker build` (Docker Desktop chưa bật).

## Next
- Push thay đổi mới lên `dev2-dat` nếu muốn build `.ipa` / APK mới kèm tính năng Quên mật khẩu & Đăng nhập Google.
- Bật phương thức **Google** trong Firebase Console (`Authentication → Sign-in method`) + thêm SHA-1 (Android) để dùng Google Sign-In trên máy thật; cấu hình `MAIL_HOST`/`MAIL_USERNAME`/`MAIL_PASSWORD` (hoặc `MAIL_DEV_OTP_PREVIEW=true` khi dev) để gửi OTP qua email thật.

## Blockers
- X3 dừng ở converter VietReceipt; `GroupServiceImpl.deleteGroup` có lỗi khoá ngoại từ trước khi nhóm có khoản chi.
