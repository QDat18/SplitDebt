# Trợ lý cảnh báo tự động

Người phụ trách: Hoàng Gia Khiêm (Nhóm 8). Kế hoạch gốc: `docs/plans/PLAN_TRO_LY_CANH_BAO.md`. Kết quả kiểm thử: `docs/testing/BAO_CAO_KIEM_THU.md`, mục 8.

## 1. Tính năng làm gì

Mỗi tối 20:00 (giờ Việt Nam), backend tự quét từng nhóm và gửi cảnh báo khi có chuyện cần để ý. Không cần ai gõ lệnh.

| Mã | Luật | Điều kiện | Kênh gửi | Khóa chống lặp |
|---|---|---|---|---|
| R1 | Nợ quá hạn | Settlement `PENDING`, `requestedAt` cũ hơn `overdueDays` (7) | Thông báo riêng người nợ | `OVERDUE:s:{id}:p{tuổi ÷ N}` (mỗi N ngày nhắc lại 1 lần) |
| R2 | Chờ xác nhận | Settlement `PAID`, `paidAt` cũ hơn `pendingConfirmDays` (3), chưa xác nhận | Thông báo riêng người nhận tiền | `PENDING_CONFIRM:s:{id}:p{tuổi ÷ N}` |
| R3 | Ngân sách tháng | Tổng chi tháng ≥ 80% / ≥ 100% `GroupSetting.monthlyBudgetLimit` | Thẻ chat + push cả nhóm | `BUDGET:g:{gid}:{yyyy-MM}:L1/L2` |
| R4 | Chi bất thường | Khoản ≥ `anomalyMinAmount` (500.000đ) và > `anomalyMultiplier` (3) × trung bình 30 ngày, có ≥ 5 khoản lịch sử | Thẻ chat; push người trả + trưởng nhóm. Chạy **ngay** khi tạo khoản chi, và quét lại lúc 20:00 | `ANOMALY:e:{expenseId}` |
| R5 | Quỹ sắp cạn | Số dư quỹ < `fundLowThreshold` (100.000đ) | Thẻ chat + push cả nhóm | `FUND_LOW:g:{gid}:tx{giao dịch làm quỹ tụt}` |
| R6 | Tổng kết tuần | Sau 20:00 Chủ nhật (hoặc thứ Hai nếu server ngủ), tuần có ≥ 1 khoản chi | Thẻ chat + push cả nhóm | `WEEKLY:g:{gid}:{ngày Chủ nhật}` |

Chỉ thành viên `ACTIVE` nhận cảnh báo. Push tôn trọng cài đặt cá nhân: R1, R2 theo công tắc "Nhắc thanh toán nợ"; R3–R6 theo công tắc mới "Cảnh báo của nhóm". Thông báo trong app vẫn được lưu kể cả khi tắt push.

R6 có một dòng nhận xét. Khi `LLM_ENABLED=true`, dòng này do LLM viết từ **số liệu tổng hợp** (tổng tiền, % thay đổi, tên danh mục, số khoản) — không gửi tên người hay chi tiết khoản chi. LLM tắt hoặc lỗi thì dùng câu mẫu.

## 2. Kiến trúc

```
GroupAlertScheduler ── 20:00 hằng ngày ──┐
   └─ khởi động: chạy bù nếu > 24h ──────┤
InternalAlertController (cron GitHub) ───┼─► GroupAlertService.runAll()
GroupAlertController /preview (demo) ────┘        │
ExpenseServiceImpl ─ ExpenseCreatedEvent ─► onExpenseCreated() (R4, sau commit)
                                                  │
                     ┌────────────────────────────┤
                     ▼                            ▼
       AlertRule (R1…R6) → AlertCandidate    deliver(): INSERT group_alerts (dedup_key UNIQUE)
       (transaction chỉ đọc)                  → BotMessenger.postCard (thẻ ALERT_*)
                                              → NotificationService.createAndPush (GROUP_ALERT_*)
```

- **Chống gửi trùng:** mỗi cảnh báo có `dedup_key` duy nhất. Trước khi gửi, service INSERT bản ghi trong transaction riêng; trùng khóa thì bỏ qua. Vì vậy lịch 20:00, chạy bù khi khởi động và cron GitHub có thể cùng chạy mà không ai nhận 2 lần.
- **Giờ:** dùng bean `alertClock` (`Clock`, múi giờ `Asia/Ho_Chi_Minh`) để test đặt được giờ giả.
- **Nhật ký chạy:** bảng `alert_job_runs` (nguồn kích hoạt, số nhóm quét, số cảnh báo gửi, trạng thái).

### Bảng mới (JPA `ddl-auto: update` tự tạo)

| Bảng | Nội dung |
|---|---|
| `group_alerts` | Cảnh báo đã gửi: loại, `dedup_key` (UNIQUE), người nhận, gửi cả nhóm hay riêng, id tin nhắn chat, nội dung thẻ |
| `group_alert_settings` | Cấu hình mỗi nhóm: bật/tắt toàn bộ và từng luật, các ngưỡng. Nhóm chưa có dòng nào dùng giá trị mặc định |
| `alert_job_runs` | Nhật ký mỗi lượt quét |
| `user_settings.notify_on_group_alerts` | Cột mới, mặc định `true` |

Không thêm cột vào `group_settings`; R3 đọc hạn mức có sẵn `monthly_budget_limit`.

## 3. API

| Method | Đường dẫn | Quyền | Mô tả |
|---|---|---|---|
| GET | `/api/groups/{id}/alert-settings` | Thành viên ACTIVE | Cấu hình + `monthlyBudgetLimit` + `canEdit` |
| PUT | `/api/groups/{id}/alert-settings` | OWNER, ADMIN | Sửa cấu hình (trường null = giữ nguyên). Ngưỡng sai → 400 |
| GET | `/api/groups/{id}/alerts?days=30` | Thành viên ACTIVE | Lịch sử; cảnh báo riêng chỉ người nhận thấy |
| POST | `/api/groups/{id}/alerts/preview` | OWNER, khi `ALERTS_DEMO_ENABLED=true` | Chạy luật ngay cho nhóm (để demo). Tắt demo → 404 |
| POST | `/api/internal/alerts/run` | Header `X-Cron-Secret` | Chạy cho mọi nhóm. Thiếu/sai secret → 401. Secret rỗng trên server → luôn 401 |

## 4. Cấu hình và triển khai

Biến môi trường (đã thêm vào `api/.env.example`, đọc trong `application.yaml` mục `app.alerts`):

| Biến | Mặc định | Ý nghĩa |
|---|---|---|
| `ALERTS_ENABLED` | `true` | Tắt toàn bộ trợ lý |
| `ALERTS_CRON_SECRET` | rỗng | Secret cho `/api/internal/alerts/run`. Rỗng = endpoint bị khóa |
| `ALERTS_DEMO_ENABLED` | `false` | Bật nút chạy thử cho OWNER |
| `ALERTS_ZONE` | `Asia/Ho_Chi_Minh` | Múi giờ |
| `ALERTS_DAILY_CRON` | `0 0 20 * * *` | Giờ quét hằng ngày |
| `ALERTS_CATCH_UP_ON_STARTUP` | `true` | Chạy bù khi khởi động nếu lần chạy gần nhất > 24h |

### Render gói Free ngủ thì sao?

Server ngủ sau ~15 phút không có request, nên `@Scheduled` lúc 20:00 có thể bị lỡ. Có 3 lớp:

1. `@Scheduled` 20:00 — chạy nếu server đang thức.
2. Chạy bù khi khởi động — lần đầu server thức dậy sau > 24h sẽ quét ngay.
3. GitHub Actions `.github/workflows/alerts-cron.yml` — 12:55 UTC (19:55 VN) gọi `/api/health` để đánh thức, rồi gọi `/api/internal/alerts/run`. Có nút chạy tay (`workflow_dispatch`).

Cần tạo 2 GitHub secret (Settings › Secrets and variables › Actions):

| Secret | Giá trị |
|---|---|
| `RENDER_API_URL` | Địa chỉ backend, ví dụ `https://<tên-service>.onrender.com` |
| `ALERTS_CRON_SECRET` | Trùng biến `ALERTS_CRON_SECRET` đặt trên Render |

Thiếu secret thì workflow chỉ in cảnh báo và bỏ qua, không báo lỗi.

## 5. Giao diện (Flutter)

- **Thẻ cảnh báo trong chat:** `ALERT_INFO` (xanh dương), `ALERT_WARN` (cam), `ALERT_DANGER` (đỏ). Nút trên thẻ dùng liên kết `app://settlements|expense|fund|group?groupId=…` và mở thẳng màn hình tương ứng (`lib/features/alerts/alert_links.dart`).
- **Cài đặt nhóm › Trợ lý cảnh báo › Cảnh báo tự động:** OWNER/ADMIN bật tắt từng luật, sửa ngưỡng; MEMBER chỉ xem.
- **Cài đặt nhóm › Trợ lý cảnh báo › Lịch sử cảnh báo:** 30 ngày gần nhất.
- **Hồ sơ › Thông báo › Cảnh báo của nhóm:** tắt push R3–R6 cho riêng mình.
- **Push `GROUP_ALERT_*`:** bấm vào mở đúng màn hình (thanh toán, khoản chi, quỹ hoặc nhóm).

## 6. Cách demo nhanh

1. Đặt `ALERTS_DEMO_ENABLED=true` trong `.env` của backend, chạy lại server.
2. Tạo 5–6 khoản chi nhỏ (khoảng 200.000đ), rồi tạo 1 khoản 1.200.000đ → thẻ "Khoản chi bất thường" hiện ngay trong chat.
3. Với các luật còn lại, OWNER gọi `POST /api/groups/{id}/alerts/preview` (Swagger) để chạy luật ngay.
4. Mở Cài đặt nhóm › Lịch sử cảnh báo để xem lại.
