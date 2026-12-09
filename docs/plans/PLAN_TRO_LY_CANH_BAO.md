# Kế hoạch: Trợ lý cảnh báo tự động

**Nhóm 8:** Ứng dụng quản lý chi tiêu nhóm tích hợp sổ công nợ (SplitDebt)
**Ngày lập:** 09/12/2026, dựa trên mã nguồn `main` commit `3f242d8`
**Người đề xuất phụ trách:** Hoàng Gia Khiêm (backend + Flutter), phối hợp Hoàng Quang Đạt (thanh toán, LLM)

---

## 1. Vì sao làm tính năng này

### 1.1. Khớp trực tiếp tiêu chí chấm

Phần 3 "Triển khai và đánh giá giải pháp" bị trừ 1,0 điểm. Một tiêu chí trong phần này là:

> *Module 5 – cảnh báo, thông báo hoặc nhận xét tự động dựa trên dữ liệu.*

Tính năng này cũng là **tính năng nâng cao có kiểm thử** cho phần 4 (đang 0/0,5 điểm).

### 1.2. Hiện trạng trong mã nguồn

| Thứ đã có | Vấn đề |
|---|---|
| `GroupSetting.monthlyBudgetLimit`: ô nhập **ngân sách tháng của nhóm** | Chỉ được lưu và hiển thị. **Không có chỗ nào cảnh báo khi vượt** |
| `UserSetting.notifyOnDebtReminder`: công tắc "nhắc nợ" | Chỉ dùng khi có người gõ `/nhacno`. **Không có nhắc tự động** |
| `Settlement` có `requestedAt`, `paidAt`, `confirmedAt` | Không ai theo dõi khoản nợ treo lâu, hay khoản đã trả mà người nhận chưa bấm xác nhận |
| Quỹ nhóm (`GroupFundTransaction`) | Không cảnh báo khi quỹ sắp hết |
| `@EnableScheduling` + 2 tác vụ định kỳ (`GroupOrderScheduler`, `RecurringExpenseScheduler`) | Chỉ phục vụ đặt đơn và chi tiêu định kỳ |
| `BotMessenger`, `BotCard`, `NotificationService.createAndPush`, LLM (`LlmClient`) | Có sẵn hạ tầng gửi thẻ vào chat, gửi push và viết câu tự nhiên. **Chỉ cần nối vào** |

**Kết luận:** dữ liệu và hạ tầng đều đã có. Phần còn thiếu là **bộ luật quét dữ liệu định kỳ và chủ động báo cho đúng người**.

---

## 2. Mục tiêu và phạm vi

### 2.1. Mục tiêu

1. Tự phát hiện **6 tình huống** cần chú ý trong nhóm (mục 3) mà không cần ai gõ lệnh.
2. Báo **đúng người, đúng lúc, không lặp, không làm phiền**.
3. Mỗi cảnh báo có **hành động bấm được ngay**: mở VietQR, xác nhận đã nhận tiền, xem khoản chi, góp quỹ.
4. Có **số liệu và test** làm minh chứng cho báo cáo.

### 2.2. Ngoài phạm vi

- Cảnh báo **không tự sửa dữ liệu** (không tự hủy khoản chi, không tự đổi trạng thái thanh toán).
- Không gửi email hay SMS, chỉ dùng thẻ trong chat nhóm và push.
- Không dùng LLM để quyết định có cảnh báo hay không. LLM (nếu bật) chỉ viết lời nhận xét cho bản tổng kết tuần.

---

## 3. Sáu luật cảnh báo

| Mã | Luật | Điều kiện kích hoạt (mặc định) | Gửi cho ai | Kênh | Hành động trên thẻ | Chống lặp |
|---|---|---|---|---|---|---|
| **R1** | **Nợ quá hạn** | `Settlement.status = PENDING` và `requestedAt` cũ hơn **7 ngày** | Người nợ | Push + mục Thông báo (riêng tư, không đăng vào chat nhóm) | [Mở VietQR] | 1 lần / khoản / 7 ngày |
| **R2** | **Đã trả, chờ xác nhận lâu** | `status = PAID` và `paidAt` cũ hơn **3 ngày**, chưa có `confirmedAt` | Người nhận tiền | Push + Thông báo | [Đã nhận tiền] | 1 lần / khoản / 3 ngày |
| **R3** | **Sắp vượt / đã vượt ngân sách nhóm** | Nhóm có `monthlyBudgetLimit`. Tổng chi trong tháng ≥ **80%** (mức 1) hoặc ≥ **100%** (mức 2) | Cả nhóm | Thẻ trong chat + push | [Xem thống kê] | Mỗi mức 1 lần / tháng |
| **R4** | **Khoản chi bất thường** | Khoản chi mới > **3 lần** trung bình 30 ngày của nhóm **và** ≥ 500.000đ, nhóm có ít nhất 5 khoản chi trong lịch sử | Người tạo khoản chi + Trưởng nhóm | Thẻ trong chat | [Xem khoản chi] | 1 lần / khoản chi |
| **R5** | **Quỹ sắp cạn** | Nhóm đã dùng quỹ, số dư quỹ < **100.000đ** | Cả nhóm | Thẻ trong chat + push | [Góp quỹ] | 1 lần, chỉ báo lại sau khi quỹ đã lên trên ngưỡng rồi lại tụt xuống |
| **R6** | **Tổng kết tuần** | 20:00 Chủ nhật, nhóm có ít nhất 1 khoản chi trong tuần | Cả nhóm | Thẻ trong chat (push nhẹ) | [Xem gợi ý xén nợ] | 1 lần / tuần |

**Lý do thiết kế:**
- **R1 và R2 gửi riêng**, không đăng vào chat nhóm, để không làm người nợ ngại trước cả nhóm.
- **R4 có ngưỡng tối thiểu** 500.000đ và yêu cầu đủ 5 khoản chi lịch sử. Như vậy tránh báo nhầm khi nhóm mới tạo, hoặc khi trung bình quá nhỏ (ví dụ trung bình 20k thì một khoản 70k không đáng báo).
- **R5 dùng cơ chế "báo lại khi lên rồi tụt"** để không báo mỗi ngày khi quỹ vẫn đang thấp.

### 3.1. Nội dung tổng kết tuần (R6)

```
📊 Tổng kết tuần 02/12 – 08/12 · Nhóm Đà Lạt
• Tổng chi: 2.450.000đ (↑ 35% so với tuần trước)
• Chi nhiều nhất: Ăn uống 1.200.000đ
• Người trả nhiều nhất: Hoàng Quang Đạt (4 khoản)
• Còn 3 khoản nợ chưa xong. Xén nợ tối ưu chỉ cần 2 lần chuyển khoản.
💬 Tuần này nhóm chi nhiều cho ăn uống; cân nhắc gom các bữa tối để tiết kiệm phí ship.   ← dòng nhận xét (tùy chọn, LLM)
[Xem gợi ý xén nợ]
```

- Các con số do backend tính (`FinancialStatsService`, `DebtCalculationService`, `SmartSettlementService`).
- Dòng nhận xét cuối: nếu `app.llm.enabled = true`, gửi **chỉ các con số tổng hợp** (không gửi tên người, không gửi chi tiết khoản chi) cho LLM viết 1–2 câu. LLM tắt hoặc lỗi thì dùng câu mẫu theo luật, hoặc bỏ dòng này.

---

## 4. Thiết kế kỹ thuật

### 4.1. Sơ đồ

```
            ┌───────────────────────────────┐
 20:00 hằng │  GroupAlertScheduler          │◄── GitHub Actions (cron) gọi /api/internal/alerts/run
 ngày       │  @Scheduled + chạy bù khi     │◄── ApplicationReadyEvent (server vừa thức dậy)
            │  server khởi động             │
            └──────────────┬────────────────┘
                           ▼
            ┌───────────────────────────────┐        Khoản chi mới (sự kiện sau commit)
            │  GroupAlertService            │◄────── ExpenseCreatedEvent ─── R4 chạy ngay
            │  for mỗi nhóm đang hoạt động  │
            │    for mỗi AlertRule          │
            └──────────────┬────────────────┘
                           ▼
         AlertRule (R1..R6) ──► List<AlertCandidate> (type, dedupKey, người nhận, nội dung)
                           ▼
            ┌───────────────────────────────┐
            │  Chống lặp: bảng group_alerts │  dedupKey đã có → bỏ qua
            └──────────────┬────────────────┘
                           ▼
     BotMessenger.postCard (thẻ ALERT)   +   NotificationService.createAndPush (tôn trọng cài đặt)
```

### 4.2. Cấu trúc luật (giống mẫu `BotCommand` đã có)

```java
public interface AlertRule {
    AlertType type();                       // OVERDUE_DEBT, PENDING_CONFIRMATION, BUDGET, ANOMALY, FUND_LOW, WEEKLY_SUMMARY
    boolean enabledFor(GroupAlertSetting s);
    List<AlertCandidate> evaluate(Group group, GroupAlertSetting s, LocalDateTime now);
}

public record AlertCandidate(
    AlertType type,
    String dedupKey,            // vd "OVERDUE:settlement:123:2026-W50", "BUDGET:group:7:2026-12:L2"
    List<Long> recipientIds,    // rỗng = cả nhóm
    boolean postToGroupChat,
    BotCard card,
    String pushTitle,
    String pushBody,
    Map<String, String> data    // groupId, settlementId, expenseId... để mở đúng màn hình
) {}
```

Mỗi luật là một lớp `@Component` riêng (`OverdueDebtRule`, `PendingConfirmationRule`, `GroupBudgetRule`, `AnomalousExpenseRule`, `FundLowRule`, `WeeklySummaryRule`). Thêm luật mới chỉ cần thêm một lớp.

### 4.3. Dữ liệu mới

**Bảng `group_alerts`** (nhật ký và chống lặp):

| Cột | Kiểu | Ghi chú |
|---|---|---|
| `id` | bigint | |
| `group_id` | bigint, FK | |
| `type` | varchar(40) | `AlertType` |
| `dedup_key` | varchar(200), **unique** | Chống gửi lặp, kể cả khi 2 server hoặc 2 lần chạy trùng nhau |
| `recipient_ids` | text | Danh sách id người nhận (JSON) |
| `message_id` | bigint, null | Thẻ trong chat (nếu có) |
| `payload` | text | Nội dung thẻ (JSON), dùng cho màn lịch sử cảnh báo |
| `created_at` | timestamp | |

**Bảng `group_alert_settings`** (ngưỡng theo nhóm; tách riêng để không sửa `GroupSetting` của Đạt):

| Cột | Mặc định |
|---|---|
| `alerts_enabled` | `true` |
| `overdue_days` | 7 |
| `pending_confirm_days` | 3 |
| `anomaly_multiplier` | 3.0 |
| `anomaly_min_amount` | 500000 |
| `fund_low_threshold` | 100000 |
| `weekly_summary_enabled` | `true` |

Ngân sách tháng **dùng lại** `GroupSetting.monthlyBudgetLimit` đã có.

**Cài đặt của từng người:**
- R1 và R2 dùng lại `UserSetting.notifyOnDebtReminder`.
- Thêm cột `notify_on_group_alerts` (mặc định `true`) vào `UserSetting` cho R3–R6. Tắt cột này thì **không nhận push**, nhưng thẻ trong chat nhóm vẫn hiện.

Hai bảng mới và cột mới đều tự tạo nhờ `ddl-auto: update`.

### 4.4. Vấn đề server Render gói Free "ngủ"

Render gói Free tự tắt server khi 15 phút không có request, nên **`@Scheduled` lúc 20:00 sẽ không chạy nếu server đang ngủ**. Cách xử lý, dùng cả hai:

1. **Đánh thức bằng GitHub Actions** (nhóm đã có CI): thêm workflow `alerts-cron.yml` chạy theo lịch lúc 12:55 UTC (19:55 giờ Việt Nam).
   - Bước 1: gọi `GET /api/health` để đánh thức server.
   - Bước 2: gọi `POST /api/internal/alerts/run`, kèm header `X-Cron-Secret` lấy từ GitHub Secrets.
2. **Chạy bù khi khởi động:** lắng nghe `ApplicationReadyEvent`. Nếu lần chạy gần nhất (bảng `alert_job_runs`) đã cách hơn 24 giờ thì chạy ngay.

Nhờ bảng `group_alerts` có `dedup_key` unique, **chạy nhiều lần cũng không gửi trùng**.

> Lưu ý: lịch của GitHub Actions có thể trễ vài phút đến vài chục phút khi hệ thống bận. Với cảnh báo hằng ngày, mức trễ này chấp nhận được.

### 4.5. API mới

| Phương thức | Đường dẫn | Quyền | Mô tả |
|---|---|---|---|
| `GET` | `/api/groups/{id}/alert-settings` | Thành viên | Xem ngưỡng cảnh báo |
| `PUT` | `/api/groups/{id}/alert-settings` | OWNER, ADMIN | Sửa ngưỡng, bật/tắt từng luật |
| `GET` | `/api/groups/{id}/alerts?days=30` | Thành viên | Lịch sử cảnh báo của nhóm (chỉ các cảnh báo gửi cả nhóm và cảnh báo gửi cho chính mình) |
| `POST` | `/api/internal/alerts/run` | Header `X-Cron-Secret` | Chạy toàn bộ luật (cho cron) |
| `POST` | `/api/groups/{id}/alerts/preview` | OWNER, **chỉ khi** `app.alerts.demo-enabled = true` | Chạy luật cho 1 nhóm ngay lập tức, phục vụ demo khi bảo vệ |

### 4.6. Flutter

| Thành phần | Mô tả |
|---|---|
| Thẻ bot loại `ALERT` | Màu theo mức: vàng (nhắc), đỏ (vượt ngân sách, bất thường), xanh dương (tổng kết). Nút hành động mở đúng màn hình: VietQR, chi tiết khoản chi, quỹ, thống kê |
| Push `GROUP_ALERT_*` | Bấm vào thì mở đúng nhóm hoặc khoản thanh toán (dùng deep link FCM đã có) |
| Cài đặt nhóm → **"Cảnh báo tự động"** | OWNER/ADMIN chỉnh ngưỡng và bật/tắt từng luật. MEMBER chỉ xem |
| Cài đặt thông báo cá nhân | Thêm công tắc "Cảnh báo của nhóm" |
| Màn **"Lịch sử cảnh báo"** trong nhóm | Danh sách cảnh báo 30 ngày gần nhất |

---

## 5. An toàn và quyền riêng tư

| Vấn đề | Cách xử lý |
|---|---|
| Người nợ bị "bêu" trước nhóm | R1 và R2 chỉ gửi riêng. Thẻ trong chat nhóm không ghi tên người nợ cụ thể |
| Cảnh báo bất thường làm người tạo khó chịu | Câu chữ trung tính: "Khoản chi này lớn hơn thường lệ, bạn kiểm tra giúp có nhập đúng số không nhé" |
| Bị spam | Chống lặp bằng `dedup_key`; tôn trọng công tắc của từng người; không gửi luật R3–R6 khi `alerts_enabled = false` |
| Endpoint cron bị gọi trái phép | Bắt buộc header `X-Cron-Secret` (so sánh thời gian hằng); lấy secret từ biến môi trường, không commit |
| Dữ liệu gửi cho LLM (tổng kết tuần) | Chỉ gửi số liệu tổng hợp (tổng tiền, % thay đổi, tên danh mục). Không gửi tên người, email, số tài khoản |
| Người đã rời nhóm | Chỉ gửi cho thành viên `ACTIVE` tại thời điểm chạy |

---

## 6. Kế hoạch kiểm thử

Mọi luật nhận thời gian qua `Clock` để test giả lập "8 ngày sau", "Chủ nhật 20:00"… mà không phải chờ thời gian thật.

### 6.1. Unit test từng luật

| Mã | Luật | Dữ liệu | Mong đợi |
|---|---|---|---|
| AL-01 | R1 | Khoản PENDING, `requestedAt` cách 8 ngày | 1 cảnh báo, gửi người nợ |
| AL-02 | R1 | Khoản PENDING, cách 6 ngày | Không có cảnh báo |
| AL-03 | R1 | Người nợ tắt `notifyOnDebtReminder` | Có ghi `group_alerts`, **không** gửi push |
| AL-04 | R2 | Khoản PAID, `paidAt` cách 4 ngày, chưa xác nhận | 1 cảnh báo, gửi người nhận |
| AL-05 | R3 | Ngân sách 3.000.000đ, đã chi 2.500.000đ (83%) | Cảnh báo mức 1 |
| AL-06 | R3 | Đã chi 3.100.000đ (103%) sau khi đã báo mức 1 | Thêm cảnh báo mức 2, không báo lại mức 1 |
| AL-07 | R3 | Nhóm không đặt ngân sách | Không có cảnh báo |
| AL-08 | R4 | Trung bình 30 ngày 200.000đ (8 khoản), khoản mới 900.000đ | Có cảnh báo |
| AL-09 | R4 | Trung bình 200.000đ, khoản mới 550.000đ (< 3 lần) | Không có cảnh báo |
| AL-10 | R4 | Nhóm mới, mới có 2 khoản chi | Không có cảnh báo (chưa đủ lịch sử) |
| AL-11 | R5 | Quỹ 80.000đ, ngưỡng 100.000đ | Có cảnh báo |
| AL-12 | R5 | Đã báo, quỹ vẫn 80.000đ hôm sau | Không báo lại |
| AL-13 | R5 | Quỹ lên 300.000đ rồi tụt xuống 50.000đ | Báo lại |
| AL-14 | R6 | Chủ nhật 20:00, tuần có 5 khoản chi | 1 thẻ tổng kết, số liệu đúng với dữ liệu mẫu |
| AL-15 | R6 | Tuần không có khoản chi nào | Không gửi |
| AL-16 | R6 | LLM tắt hoặc lỗi | Vẫn gửi tổng kết, dùng câu mẫu |

### 6.2. Test tích hợp

| Mã | Nội dung | Mong đợi |
|---|---|---|
| AL-20 | Chạy toàn bộ luật **2 lần liên tiếp** | Lần 2 không gửi thêm gì (chống lặp) |
| AL-21 | Gọi `/api/internal/alerts/run` không có hoặc sai secret | HTTP 401, không chạy |
| AL-22 | MEMBER gọi `PUT /alert-settings` | HTTP 403 |
| AL-23 | `alerts_enabled = false` | Không có cảnh báo nào của nhóm |
| AL-24 | Người đã rời nhóm | Không nhận cảnh báo |
| AL-25 | Tạo khoản chi bất thường qua API | Thẻ R4 xuất hiện ngay trong chat, không phải chờ tới 20:00 |
| AL-26 | Server khởi động khi lần chạy gần nhất cách 30 giờ | Tự chạy bù 1 lần |

### 6.3. Flutter

- Widget test thẻ ALERT: đúng màu theo mức, đúng nút hành động.
- MEMBER mở "Cảnh báo tự động": chỉ xem, không sửa được.

### 6.4. Kịch bản demo khi bảo vệ (khoảng 2 phút)

1. Mở Cài đặt nhóm, đặt ngân sách 1.000.000đ.
2. Tạo khoản chi 900.000đ, rồi bấm "Chạy thử cảnh báo" (`/alerts/preview`, chỉ bật ở môi trường demo). Thẻ "Nhóm đã dùng 90% ngân sách tháng" hiện ra.
3. Tạo khoản chi 3.000.000đ. Thẻ "Khoản chi lớn hơn thường lệ" hiện ngay.
4. Mở "Lịch sử cảnh báo".
5. Chạy thử lần 2 để cho thấy **không gửi trùng**.

---

## 7. Lộ trình

| Bước | Việc | Kết quả bàn giao | Thời gian |
|---|---|---|---|
| 1 | Bảng `group_alerts`, `group_alert_settings`, `alert_job_runs`; interface `AlertRule`; `GroupAlertService` (chống lặp, gửi thẻ, gửi push) | Khung chạy được, có test chống lặp | 0,5 ngày |
| 2 | Luật R1, R2, R3, R5 + unit test AL-01 → AL-07, AL-11 → AL-13 | 4 luật dữ liệu "tĩnh" chạy đúng | 0,5 ngày |
| 3 | R4 (sự kiện sau khi tạo khoản chi) + R6 (tổng kết tuần, LLM tùy chọn) + test | Đủ 6 luật | 0,5 ngày |
| 4 | Scheduler, chạy bù khi khởi động, endpoint cron + secret, workflow GitHub Actions, API cài đặt/lịch sử/preview + test AL-20 → AL-26 | Chạy được trên Render gói Free | 0,5 ngày |
| 5 | Flutter: thẻ ALERT, màn cài đặt, lịch sử, công tắc thông báo + widget test | Hoàn chỉnh trên app | 0,5–1 ngày |
| 6 | Viết vào báo cáo: mô tả Module 5, bảng luật, bảng test, ảnh demo | Minh chứng cho phần 3 và 4 | 0,5 ngày |

**Tổng:** khoảng 3–3,5 ngày.

**Nếu thời gian gấp:** làm bước 1 → 2 → 4 (chỉ phần backend + scheduler) và trên Flutter chỉ cần thẻ ALERT. Khoảng 2 ngày là đủ demo và đủ minh chứng cho tiêu chí Module 5. R4, R6 và màn cài đặt đưa vào "Hướng phát triển".

---

## 8. Tiêu chí hoàn thành

- [ ] 6 luật chạy đúng với dữ liệu mẫu, có unit test cho cả trường hợp có cảnh báo và không có cảnh báo.
- [ ] Chạy nhiều lần không gửi trùng (AL-20).
- [ ] Tôn trọng công tắc thông báo của từng người (AL-03).
- [ ] R1 và R2 không lộ tên người nợ trong chat nhóm.
- [ ] Chạy được trên Render gói Free nhờ cron GitHub Actions và chạy bù khi khởi động.
- [ ] Endpoint cron có xác thực bằng secret (AL-21).
- [ ] Toàn bộ test cũ vẫn xanh.
- [ ] Báo cáo có mục "Module 5 – cảnh báo tự động" với bảng luật, bảng test và ảnh demo.

---

## 9. Rủi ro và phương án dự phòng

| Rủi ro | Khả năng | Phương án |
|---|---|---|
| Server ngủ nên cảnh báo hằng ngày không chạy | Cao (gói Free) | Cron GitHub Actions + chạy bù khi khởi động (mục 4.4) |
| Cảnh báo bất thường báo nhầm nhiều | Trung bình | Ngưỡng tối thiểu 500.000đ, cần đủ 5 khoản lịch sử, ngưỡng chỉnh được theo nhóm |
| Người dùng thấy phiền | Trung bình | Chống lặp, công tắc tắt từng loại, R1/R2 gửi riêng |
| Trùng việc với thành viên khác | Thấp | Tách bảng `group_alert_settings` riêng, không sửa `GroupSetting`. Báo trước với Đạt vì R4 cần thêm sự kiện trong `ExpenseServiceImpl` |
| Sửa `ExpenseServiceImpl` để phát sự kiện R4 gây lỗi chỗ khác | Thấp | Chỉ thêm 1 dòng `publishEvent` sau khi lưu, xử lý bằng `@TransactionalEventListener(AFTER_COMMIT)` + `@Async`; chạy lại toàn bộ test |

---

## 10. Đưa vào báo cáo

- **Chương 3 (Triển khai):** mục "Module 5 – Trợ lý cảnh báo tự động" gồm sơ đồ mục 4.1, bảng 6 luật (mục 3), cách chống lặp và cách chạy trên Render gói Free.
- **Chương kiểm thử:** bảng AL-01 → AL-26 kèm kết quả thực tế.
- **Phần mở rộng:** dùng làm "tính năng nâng cao có minh chứng". So sánh với các phương án khác (trả nợ trong chat, SePay, bù trừ liên nhóm) để giải thích vì sao chọn tính năng này trước.
