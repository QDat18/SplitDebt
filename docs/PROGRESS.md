# Tiến độ dự án SplitDebt (nhánh `dev2-dat`)

## Đã hoàn thành (Done)
- Đồng bộ `dev2-dat` với `origin/main` (`d696a43`, gồm kiến trúc Bot mới của `dev4-khiem`).
- Tích hợp Hybrid LLM ("Luật trước, LLM sau") mặc định **DeepSeek** (`DeepSeekLlmClient` + `RoutingLlmClient`) kèm **Reliability** (timeout 5s, retry 1x, circuit breaker 60s, SHA-256 cache) & **Zero-PII Guardrail** (`LlmSafetyGuardrail` `NFKC`, xóa zero-width, che `[EMAIL]`/`[PHONE]`/`[NUM]`, ẩn danh `M1..Mn`).
- Vá triệt để lỗi đọc hóa đơn OCR (`receipt_keywords.dart`, `row_classifier.dart`, `rule_based_receipt_parser.dart`): chặn số hóa đơn/mã đơn/số `00xxxx`, bắt tổng tiền bị gãy dòng, tự loại bỏ dòng tổng bị lặp ở cuối `items[]`, và tô nổi nút `"Tách lại bằng AI (Sửa dấu & lệch tổng)"` trên `ReceiptPreviewSheet` khi phát hiện cảnh báo/lệch tổng.
- Nâng prompt `ReceiptLlmParser` để DeepSeek tự khôi phục dấu tiếng Việt bị mất từ ML Kit `latin`.
- Xác minh: `flutter analyze` (`0` lỗi), `flutter test -j 1` (`306` passed, `1` skipped, `0` failures), `LlmGuardrailAndBenchmarkTest` (`17/17` pass).

## Đang làm (In progress)
- Không có.

## Tiếp theo (Next)
- Chờ người dùng review và quyết định commit/push; set `LLM_ENABLED=true`, `LLM_MODEL=deepseek-flash` (hoặc `deepseek-chat`) và `DEEPSEEK_API_KEY` khi chạy backend để bật AI thật.

## Vướng mắc (Blockers)
- Không có.
