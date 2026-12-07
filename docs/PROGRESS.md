# Tiến độ SplitDebt (Receipt OCR)

## Done
- **Nền tảng, Thương hiệu, 5 tính năng ngách, Quên mật khẩu/Google Sign-In, Deep-link Push & Bot Chat Telegram:** Hoàn tất.
- **Hiển thị đầy đủ các món quét OCR trên mọi chế độ chia:**
  - Backend ([ExpenseServiceImpl.java](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/main/java/com/splitdebt/api/service/impl/ExpenseServiceImpl.java)): Luôn lưu danh sách `ExpenseItem` bất kể `splitType` (`EQUAL`/`AMOUNT`/`PERCENT`/`WEIGHT`/`ITEM`), hiển thị đầy đủ trên chi tiết khoản chi & Hóa đơn Web công khai.
  - Frontend ([create_expense_screen.dart](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/frontend/lib/features/expenses/create_expense_screen.dart), [expense_read_screen.dart](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/frontend/lib/features/expenses/expense_read_screen.dart)): Gán sẵn người chia mặc định cho các món quét OCR, luôn gửi `items` khi lưu, hiển thị thẻ chi tiết các món OCR ngay trên form tạo và danh sách thành viên chia từng món trên màn chi tiết.
- **Lịch tự động tạo Khoản chi định kỳ (`@Scheduled`):** Bật `@EnableScheduling` ([ApiApplication.java](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/main/java/com/splitdebt/api/ApiApplication.java)), tạo [RecurringExpenseScheduler.java](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/main/java/com/splitdebt/api/service/RecurringExpenseScheduler.java) (cron 8h sáng hàng ngày giờ VN) tự sinh khoản chi, đẩy ngày chạy kế tiếp, bắn Push Notification `RECURRING_EXPENSE_CREATED` (deep-link trong [push_notification_service.dart](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/frontend/lib/features/notifications/push_notification_service.dart)) & thông báo vào Chat nhóm.
- **Kiểm thử sau chỉnh sửa:** `.\mvnw.cmd test` **117/117 PASS**; `flutter analyze --no-fatal-infos --no-fatal-warnings` **0 errors**; `flutter test -j 1` **294 passed, 1 skipped (`holdout`)**.

## In progress
- Chưa kiểm thử thủ công trên máy ảo `Pixel_8a` và chưa chạy `docker build`.

## Next
- Commit & push các nâng cấp mới (Bot Chat, Deep-link Push, OCR chi tiết món, Recurring Scheduler) lên `dev2-dat` nếu muốn build lại `.ipa` / APK.

## Blockers
- X3 dừng ở converter VietReceipt; `GroupServiceImpl.deleteGroup` có lỗi khoá ngoại từ trước khi nhóm có khoản chi.
