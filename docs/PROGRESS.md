# Tiến độ SplitDebt (Receipt OCR)

## Done
- **Nền tảng cốt lõi (OCR, Privacy Consent, Group Chat, Android Release, Backend Deploy, Deep Link QR, Midnight Navy UI, Mock JSON Server, VietQR, Ngân sách cá nhân & Quick IOU):** Hoàn tất và đã kiểm thử xuyên suốt.
- **Nhận diện thương hiệu & App Icon:** Tạo `app_icon.png` / `app_icon_foreground.png` (`#0A1628` → `#1D4ED8` + Mint `#4ADE80`), chạy `flutter_launcher_icons` sinh icon Android/iOS/Web và đồng bộ gradient `AppMark`.
- **Thành viên Khách & Hóa đơn Web công khai (`/public/**`):** Thêm `User.guest`, `Expense.shareToken`, `POST /api/groups/{groupId}/guests`, `PublicBillController` (`GET /public/bills/{shareToken}` & `GET /public/orders/{orderId}` kèm VietQR), UI `Thêm Khách` ở `GroupDetailScreen` và nút chia sẻ trên `ExpenseReadScreen`.
- **Thủ quỹ ảo — Quỹ nhóm (`GroupFundController` & `GroupFundScreen`):** Ghi nhận `CONTRIBUTION`, `EXPENSE_PAYOUT`, `REFUND` (`/api/v1/groups/{groupId}/fund/**`), tự động tính chia đều và số tiền hoàn/thu thêm cuối chuyến; gắn nút `Quỹ nhóm` trên `GroupDetailScreen`.
- **Nhắc nợ Bot theo ngữ cảnh & Huy hiệu Uy tín:** Thêm `POST /api/groups/{groupId}/settlements/{settlementId}/nudge` (`POLITE`/`FUNNY`/`URGENT`) gửi vào Chat + FCM, BottomSheet chọn giọng điệu trên `live_settlement_screen.dart`; thêm `GET /api/users/me/badges` và hiển thị huy hiệu tích cực trên `ProfileScreen`.
- **Đặt đơn nhóm nâng cao (`GroupOrderScreen`):** Thêm nút `+1` đặt giống món bạn bè 1 chạm và nút chia sẻ link đơn nhóm công khai `/public/orders/{orderId}`.
- **Kiểm thử sau chỉnh sửa:** `.\mvnw.cmd test` **112/112 PASS** (gồm 4 test mới trong `NicheFeaturesControllerTest`); `flutter analyze --no-fatal-infos --no-fatal-warnings` **0 errors**; `flutter test -j 1` **293 passed, 1 skipped (`holdout`)**.

## In progress
- Chưa kiểm thử thủ công trên máy ảo Android `Pixel_8a` và chưa chạy `docker build` / `smoke_deploy.ps1` (Docker Desktop chưa bật).

## Next
- Build lại APK/Web nếu cần đóng gói bộ icon và 5 tính năng mới lên thiết bị thật.
- Bật Docker Desktop để kiểm tra `docker build -t splitdebt-api api` + `smoke_deploy.ps1`, kiểm thử trên `Pixel_8a`.

## Blockers
- X3 dừng ở converter VietReceipt; `GroupServiceImpl.deleteGroup` có lỗi khoá ngoại từ trước khi nhóm có khoản chi.
