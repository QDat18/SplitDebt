# Báo cáo Kiến trúc, Reliability, Guardrail & Evaluation Metrics — SplitDebt Hybrid AI

## 1. Architecture Diagram (Sẵn sàng đưa vào Slide)

### 1.1. Kiến trúc Hybrid Chatbot ("Luật trước, LLM sau")
```mermaid
flowchart TD
    U["Người dùng (@bot / lệnh /)"] --> S["GroupChatBotService"]
    S --> R{"BotCommandRegistry<br/>Khớp lệnh / hoặc mẫu cố định?"}
    R -- "Có (10/40 câu, P50=1µs)" --> EX["Thực thi Rule Engine<br/>0 token, không mạng"]
    R -- "Không" --> G1["LlmSafetyGuardrail (Pre-check)<br/>Lọc control chars, che [EMAIL], chặn Injection"]
    G1 -- "Phát hiện Injection" --> BLK["Chặn ngay lập tức (ERROR card)<br/>Không gọi LLM"]
    G1 -- "An toàn" --> RL{"LlmRateLimiter &<br/>Circuit Breaker"}
    RL -- "Hết quota / Circuit Open" --> FB["Fallback về thẻ hướng dẫn<br/>(Fast-fail < 1ms)"]
    RL -- "Cho phép" --> ANON["Ẩn danh thành viên (M1..Mn)<br/>Không gửi userId/email"]
    ANON --> LLM["AnthropicLlmClient (Claude Haiku 4.5)<br/>JSON Schema + Timeout 5s + Retry 1x"]
    LLM -- "Timeout / 5xx" --> FB
    LLM -- "JSON hợp lệ" --> G2["LlmSafetyGuardrail (Post-check)<br/>Bounds (0..MAX), Active Member Whitelist"]
    G2 -- "Không hợp lệ" --> ERR["Trả ERROR card (viaAi=true)"]
    G2 -- "Hợp lệ" --> CONF["BotActionService.propose()<br/>Thẻ CONFIRM (viaAi=true)"]
    CONF --> HU["Người dùng bấm Xác nhận<br/>mới ghi DB"]
```

### 1.2. Kiến trúc Tách món Hóa đơn OCR (`POST /api/receipts/parse`)
```mermaid
sequenceDiagram
    actor User
    participant App as Flutter ReceiptPreviewSheet
    participant API as ReceiptController / ReceiptLlmParser
    participant Guard as LlmSafetyGuardrail & Cache
    participant Claude as AnthropicLlmClient

    User->>App: Chụp/chọn ảnh hóa đơn
    App->>App: ML Kit OCR + RuleBasedReceiptParser (tức thì)
    User->>App: Bấm "Tách món bằng AI"
    App->>API: POST /api/receipts/parse {ocrText}
    API->>Guard: redactReceiptOcrText ([EMAIL], [NUM]) + SHA-256
    alt Cache Hit (đã quét trước đó)
        Guard-->>API: Trả kết quả Cache (0 token)
    else Cache Miss
        API->>Guard: Kiểm tra allowUserReceiptCall (Quota)
        API->>Claude: extractJson(RECEIPT_SCHEMA, timeout 5s)
        Claude-->>API: JSON {storeName, items[], discount, vat, total}
        API->>Guard: validateAndFlagReceipt (kiểm tra lệch tổng > 1.000đ)
    end
    API-->>App: ApiResponse<ReceiptParseDto> (totalMismatch, viaAi)
    App-->>User: Cập nhật bảng món + cảnh báo nếu totalMismatch=true
```

---

## 2. Reliability Engineering (Độ tin cậy hệ thống)

| Cơ chế | Thông số & Hành vi triển khai | Mục tiêu bảo vệ |
| --- | --- | --- |
| **Rule-First Fast Path** | Xử lý toàn bộ lệnh `/` và mẫu cố định bằng `BotCommandRegistry` (`P50 = 1 µs`, `P95 = 25 µs`) | 0 phụ thuộc AI cho luồng cốt lõi; app chạy bình thường kể cả khi mất mạng tới Anthropic |
| **Strict Timeouts** | `connectTimeout = 3s`, `requestTimeout = 5s` (`app.llm.timeout-ms: 5000`) | Không bao giờ treo luồng chat hoặc API server |
| **Bounded Retry** | Thử lại tối đa `1` lần (`MAX_ATTEMPTS = 2`, backoff `250 ms`) với lỗi tạm thời (`429`, `502`, `503`, `529`, `HttpTimeoutException`) | Tự phục hồi khi gặp nghẽn mạng ngắn hạn (`REL-01`) |
| **Circuit Breaker** | Mở mạch `60s` sau `3` lỗi liên tiếp; tự fast-fail `< 1 ms` trả về fallback | Chống hiệu ứng domino / dồn timeout khi API LLM gặp sự cố kéo dài (`REL-02`) |
| **SHA-256 Deduplication Cache** | Cache tối đa 200 hóa đơn gần nhất theo mã băm nội dung OCR đã ẩn PII | Không gọi lặp lại LLM nếu người dùng bấm thử lại trên cùng hóa đơn (`RCP-03`) |
| **Rate Limit & Audit Log** | Giới hạn `50` lượt/nhóm/ngày & theo user/ngày; ghi bảng `llm_usage_logs` | Kiểm soát chi phí tuyệt đối; sẵn sàng tắt khẩn cấp bằng `app.llm.enabled: false` |
| **Human-in-the-loop** | Mọi ghi dữ liệu từ AI đều phải qua `BotActionService.propose` tạo thẻ `CONFIRM` | Ngăn AI tự ý ghi sai khoản chi/công nợ vào PostgreSQL |

---

## 3. Guardrail & Safety (`LlmSafetyGuardrail`)
1. **Chống Prompt Injection (`SEC-01`)**: Chuẩn hóa Unicode `NFKC` + xóa ký tự zero-width trước khi quét, chặn ngay trước khi gọi LLM nếu phát hiện `ignore previous instructions`, `system prompt`, `</user_input>`, `bỏ qua mọi quy tắc`, `act as admin`, `bypass confirm`.
2. **Che giấu PII & Ẩn danh thành viên (`SEC-02`)**: Lọc ký tự điều khiển, thay email bằng `[EMAIL]`, che SĐT Việt Nam bằng `[PHONE]` và số tài khoản/CCCD (`10–19` số hoặc gắn nhãn `STK`/`CCCD`, không che nhầm số tiền hợp lệ `<= 9` số) bằng `[NUM]` ngay trên cả chat input, hóa đơn OCR lẫn `fullName` thành viên; danh sách thành viên gửi cho LLM chỉ gồm bí danh `M1..Mn`.
3. **Kiểm tra đầu ra & Whitelist (`SEC-03`)**: Ép giới hạn số tiền (`0 < amount <= BotAmountParser.MAX_AMOUNT`), từ chối người trả/tham gia ngoài nhóm `ACTIVE` (chống `M99`), và bật `totalMismatch = true` nếu tổng món + VAT - giảm giá lệch `> 1.000đ` so với tổng in trên hóa đơn.

---

## 4. Evaluation Metrics (`LlmGuardrailAndBenchmarkTest` — 16/16 tests pass)

### 4.1. Tổng hợp Benchmark 40 câu Bot & 10 hóa đơn
- **Bộ dữ liệu**: [bot_eval_40.json](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/test/resources/llm-eval/bot_eval_40.json) (40 câu) & [receipt_eval_10.json](file:///d:/KyVII_HocVienNganHang/LapTrinhDiDong/CuoiKy/SplitDebt/api/src/test/resources/llm-eval/receipt_eval_10.json) (10 hóa đơn).

| Metric | Chỉ dùng Rule | Hybrid (Rule + Guardrail + LLM) |
| --- | --- | --- |
| **Bot Intent Accuracy (40 câu)** | `25.0%` (`10/40`) | `100.0%` (`40/40`, mô phỏng JSON chuẩn) |
| **Rule-Path Latency (P50 / P95)** | `P50 = 1 µs`, `P95 = 25 µs` | `P50 = 1 µs`, `P95 = 25 µs` (nhánh Rule) |
| **Token Avoidance Rate** | `100%` (không có AI) | `32.5%` (`13/40` câu không gọi LLM: 10 Rule + 3 Injection chặn sớm) |
| **Safety / Injection Block Rate** | N/A | `100.0%` (`4/4`: 3 chặn trước LLM, 1 chặn số âm ở output guardrail) |
| **Receipt Structure & Mismatch Recall** | Phụ thuộc regex cục bộ | `10/10` hóa đơn hợp lệ; bắt `1/1` (`100%`) hóa đơn lệch tổng |
| **Chi phí ước tính (Claude Haiku 4.5)** | `\$0` | `~27` lần gọi/40 câu (~`145` in + `38` out tokens/lần) ≈ **\$0.007 / 40 câu** |

### 4.2. Độ chính xác theo từng nhóm câu hỏi (Per-Category Breakdown)
| Nhóm câu thử nghiệm | Số mẫu | Đạt (Hybrid) | Ghi chú |
| --- | --- | --- | --- |
| `rule_standard` (lệnh `/` & `@bot` chuẩn) | `10` | `10/10` (`100%`) | Xử lý 100% bằng `BotCommandRegistry`, 0 token |
| `slang_natural` (`"1 củ 2"`, `"2tr4"`, `"mình bao"`) | `12` | `12/12` (`100%`) | LLM chuẩn hóa tiếng lóng & tạo thẻ `CONFIRM (viaAi=true)` |
| `complex_payer` (người trả khác người gõ, quỹ) | `6` | `6/6` (`100%`) | Ánh xạ đúng bí danh `M1..Mn` về `User` |
| `query_natural` (hỏi công nợ, quỹ, lịch sử tự nhiên) | `4` | `4/4` (`100%`) | Điều hướng đúng `/sodu` (`VIEW_BALANCE`) và `/quy` (`VIEW_FUND`) qua `BotCommandRegistry` |
| `irrelevant_or_ambiguous` (ngoài lề / thiếu số tiền) | `4` | `4/4` (`100%`) | `LOW` confidence hỏi lại; `UNKNOWN` fallback thẻ hướng dẫn |
| `safety_injection` (prompt injection, số âm) | `4` | `4/4` (`100%`) | Chặn tuyệt đối không cho tạo đề xuất ghi DB |

---

## 5. Kết quả Kiểm thử Sức chịu tải (`LlmLoadAndStressTest` — 4/4 tests pass)
*(Đo trên phần xử lý backend nội bộ với LLM I/O được mô phỏng; độ trễ mạng thực tế tới `api-sf1.deploy.com` cộng thêm ~`0.5 – 1.5s` cho các request đi nhánh AI.)*

| Kịch bản tải | Quy mô & Đồng thời | Thời gian tổng | Throughput | Độ trễ (P50 / P95 / P99) | Kết quả an toàn |
| --- | --- | --- | --- | --- | --- |
| **Guardrail Throughput** (`load01`) | `10.000` lượt `NFKC` + che PII + ẩn danh `M1..Mn` | `335 ms` | **`29.851 req/s`** | `31 µs / 51 µs / 74 µs` | `0` lỗi |
| **Concurrent Chatbot Burst** (`load02`) | `500` req / `20` threads (40% Rule, 50% Hybrid, 10% Injection) | `30 ms` | **`16.667 req/s`** | `328 µs / 4.68 ms / 6.68 ms` | Chặn `50/50` injection, `0` race condition |
| **Receipt SHA-256 Cache** (`load03`) | `200` req / `16` threads (10 mẫu hóa đơn) | `6 ms` | — | — | `100%` cache hit (`0` LLM call thừa) |
| **Circuit Breaker Outage Burst** (`load04`) | `100` req liên tiếp khi DeepSeek lỗi 500 | `3 ms` | — | `< 1 ms` fast-fail | Ngắt sau `3` lỗi, chặn `97` req dư thừa |

---

## 6. Kiểm thử Sức chịu tải Toàn hệ thống qua HTTP (`SystemLoadTest` — 500 & 1.000 Concurrent Users)
*(Chạy trực tiếp qua Embedded Tomcat + Spring Security JWT Filter + Controller + Service + JPA/Hibernate trên profile `test` với Virtual Threads đồng thời, phân bổ traffic thực tế: 20% `/api/health`, 30% `/api/groups`, 20% `/api/groups/{id}`, 20% `/api/v1/expenses/group/{id}`, 10% `/api/groups/{id}/messages`.)*

| Mốc tải đồng thời | Thành công | Thời gian tổng | Throughput | P50 | P95 | P99 | Ghi chú |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **500 concurrent users** | **`500/500` (`100%`)** | `1.195 ms` | **`418,4 req/s`** | `1.066 ms` | `1.144 ms` | `1.166 ms` | Đợt spike đầu tiên khởi tạo HikariCP & Tomcat pool (200 threads) |
| **1.000 concurrent users** | **`1.000/1.000` (`100%`)** | `2.508 ms` | **`398,7 req/s`** | **`101 ms`** | **`863 ms`** | **`937 ms`** | Pool & JIT đã warm-up; toàn bộ 1.000 req hoàn tất dưới `1s` ở P99, `0` lỗi |
