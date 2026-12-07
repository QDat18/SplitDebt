# Tiến độ SplitDebt (Receipt OCR)

## Done
- **Nền tảng, Thương hiệu, 5 tính năng ngách, Quên mật khẩu/Google Sign-In, Deep-link Push & Bot Chat Telegram:** Hoàn tất.
- **Hiển thị đầy đủ các món quét OCR trên mọi chế độ chia:**
  - Backend ([ExpenseServiceImpl.java](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/main/java/com/splitdebt/api/service/impl/ExpenseServiceImpl.java)): Luôn lưu danh sách `ExpenseItem` bất kể `splitType` (`EQUAL`/`AMOUNT`/`PERCENT`/`WEIGHT`/`ITEM`), hiển thị đầy đủ trên chi tiết khoản chi & Hóa đơn Web công khai.
  - Frontend ([create_expense_screen.dart](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/frontend/lib/features/expenses/create_expense_screen.dart), [expense_read_screen.dart](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/frontend/lib/features/expenses/expense_read_screen.dart)): Gán sẵn người chia mặc định cho các món quét OCR, luôn gửi `items` khi lưu, hiển thị thẻ chi tiết các món OCR ngay trên form tạo và danh sách thành viên chia từng món trên màn chi tiết.
- **Lịch tự động tạo Khoản chi định kỳ (`@Scheduled`):** Bật `@EnableScheduling` ([ApiApplication.java](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/main/java/com/splitdebt/api/ApiApplication.java)), tạo [RecurringExpenseScheduler.java](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/main/java/com/splitdebt/api/service/RecurringExpenseScheduler.java) (cron 8h sáng hàng ngày giờ VN) tự sinh khoản chi, đẩy ngày chạy kế tiếp, bắn Push Notification `RECURRING_EXPENSE_CREATED` (deep-link trong [push_notification_service.dart](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/frontend/lib/features/notifications/push_notification_service.dart)) & thông báo vào Chat nhóm.
- **Bot Chat Telegram thông minh hiểu Tiếng Việt tự nhiên (NLP):**
  - Backend ([GroupChatBotService.java](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/main/java/com/splitdebt/api/service/GroupChatBotService.java)): Hỗ trợ `/chi <số tiền> <tên> [@tên...]`, `/gopquy`, `/chiquy` và hội thoại tự nhiên qua `@bot`; parse số tiền tiếng Việt (`k`, `tr`, `m`, `củ`, `1tr5`, `240.000`), fuzzy-match tên thành viên không dấu (`@toi`/`@me`), tự tạo Expense hoặc ghi nhận Quỹ nhóm & trả lời ngay trong chat.
  - Frontend ([group_chat_screen.dart](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/frontend/lib/features/chat/group_chat_screen.dart)): Thêm chip `/chi ` (`Chi nhanh`) và gợi ý nhập liệu ngay thanh chat.
- **Kiểm thử sau chỉnh sửa:** `.\mvnw.cmd test` **118/118 PASS**; `flutter analyze --no-fatal-infos --no-fatal-warnings` **0 errors**; `flutter test -j 1` **294 passed, 1 skipped (`holdout`)**.

## In progress
- Chưa kiểm thử thủ công trên máy ảo `Pixel_8a` và chưa chạy `docker build`.

## Next
- Commit & push các nâng cấp mới (Bot Chat, Deep-link Push, OCR chi tiết món, Recurring Scheduler) lên `dev2-dat` nếu muốn build lại `.ipa` / APK.

## Blockers
- X3 dừng ở converter VietReceipt; `GroupServiceImpl.deleteGroup` có lỗi khoá ngoại từ trước khi nhóm có khoản chi.
