# Tiến độ dự án SplitDebt (nhánh `dev2-dat`)

## Đã hoàn thành (Done)
- Vá lỗi DB `deadline_warning_sent` trên PostgreSQL (`GroupOrderSession` + `PostgresColumnPatcher`).
- Nâng cấp UX Chatbot (`bot_command_sheets.dart`, `group_chat_screen.dart`), Receipt OCR (`receipt_flow.dart`, `receipt_preview_sheet.dart`) và Form Mở đơn Grab (`group_order_screen.dart`).
- Triển khai tính năng **Nhập hàng loạt món từ tin nhắn bằng AI** (`OrderParseDto`, `GroupOrderLlmParser`, `POST /api/v1/groups/{groupId}/orders/parse-text`, UI xem trước & tick chọn trên `GroupOrderScreen`) kèm Guardrail ẩn danh `M1..Mn`, chặn injection & giới hạn giá tiền.
- Kiểm chứng: `LlmGuardrailAndBenchmarkTest` (`18/18` pass), `flutter analyze` (`0` lỗi).

## Đang làm (In progress)
- Không có.

## Tiếp theo (Next)
- Chờ người dùng xác nhận commit & push các thay đổi mới lên `dev2-dat` và `main` để Render deploy.

## Vướng mắc (Blockers)
- Không có.
