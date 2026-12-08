# Báo cáo kiểm thử SplitDebt

**Nhóm 8:** Ứng dụng quản lý chi tiêu nhóm tích hợp sổ công nợ
**Ngày chạy:** 08/12/2026, nhánh `dev4-khiem`, dựa trên commit `d61bb1b` cộng các thay đổi trong lần cập nhật này
**Mục đích:** trả lời góp ý "test chưa sâu" của giảng viên. Bổ sung kiểm thử theo vai trò, kiểm thử có đối chiếu số liệu, kiểm thử ngoại lệ, và phân tích lỗi → nguyên nhân → cách sửa → cách kiểm chứng.

---

## 1. Cách chạy lại

**Backend** (Java 21, dùng H2 trong bộ nhớ, không cần Supabase):

```powershell
cd api
.\mvnw.cmd test
# Chỉ chạy các bộ test trong báo cáo này:
.\mvnw.cmd test -Dtest="RolePermissionMatrixTest,ApiInputAndErrorTest,ExpenseRollbackNoTxTest,SplitAndSettlementDatasetTest"
```

Kết quả từng lớp test nằm ở `api/target/surefire-reports/`.

**Flutter:**

```powershell
cd frontend
flutter test
```

---

## 2. Tổng hợp kết quả

| Phần | Số test | Đạt | Không đạt | Bỏ qua | Ghi chú |
|---|---|---|---|---|---|
| Backend (JUnit 5 + MockMvc) | 214 | 213 | 0 | 1 | Test bị bỏ qua là RP-14, một hạn chế đã biết (mục 6.4) |
| Flutter (`flutter test`) | 305 | 302 | 0 | 3 | 3 test được đánh dấu bỏ qua sẵn trong mã nguồn |

Các bộ test mới thêm trong lần này:

| File test | Số test | Nội dung |
|---|---|---|
| `controller/RolePermissionMatrixTest.java` | 32 (31 đạt, 1 bỏ qua) | Ma trận phân quyền theo vai trò (mục 3) |
| `service/SplitAndSettlementDatasetTest.java` | 9 | Đối chiếu số liệu chia tiền và Smart Settlement (mục 4) |
| `controller/ApiInputAndErrorTest.java` | 14 | Đầu vào sai, ràng buộc, quyền truy cập, lỗi xác thực (mục 5) |
| `controller/ExpenseRollbackNoTxTest.java` | 1 | Khoản chi không bị lưu khi chia tiền sai (mục 5, 6.2) |
| `testing/TestFixtures.java` | — | Hàm dựng dữ liệu dùng chung |

Trước lần cập nhật này, cả bộ test backend **có 1 test luôn đỏ** (`GroupBoardControllerTest`). Lỗi đó đã được tìm ra nguyên nhân và sửa (mục 6.1). Bây giờ toàn bộ test đều đạt.

---

## 3. Kiểm thử theo vai trò

**Dữ liệu dựng cho mỗi test** (nhóm "Đà Lạt"):

| Người | Vai trò | Ghi chú |
|---|---|---|
| Owner | OWNER | Trưởng nhóm |
| Admin | ADMIN | |
| Member | MEMBER | |
| Payer | MEMBER | Người trả khoản chi "Thuê xe" 400.000đ, chia đều Owner/Admin/Member/Payer (mỗi người 100.000đ) |
| Extra | MEMBER | Không tham gia khoản chi nào, nên không nợ ai |
| Outsider | — | Không thuộc nhóm |

Sau khoản chi trên: Owner, Admin, Member mỗi người **nợ Payer 100.000đ**; Extra có số dư 0.

**Kết quả** (mã HTTP mong đợi so với thực tế):

| Mã | Thao tác | OWNER | ADMIN | MEMBER | PAYER | OUTSIDER | Kết quả |
|---|---|---|---|---|---|---|---|
| RP-01 | Xóa khoản chi do người khác trả | 200 / 200 | 200 / 200 | 403 / 403 | 200 / 200 (khoản của chính mình) | 403 / 403 | Đạt |
| RP-02 | Xem danh sách khoản chi của nhóm | 200 / 200 | 200 / 200 | 200 / 200 | — | 403 / 403 | Đạt |
| RP-03 | Xem danh sách thành viên | 200 / 200 | — | 200 / 200 | — | 403 / 403 | Đạt |
| RP-04 | Xóa thành viên Extra (không nợ) | 200 / 200 | 200 / 200 | 403 / 403 | — | 403 / 403 | Đạt |
| RP-05 | ADMIN xóa Trưởng nhóm | — | 403 / 403 | — | — | — | Đạt |
| RP-06 | Owner xóa Member đang nợ 100.000đ | 409 / 409 | — | — | — | — | Đạt |
| RP-07 | Rời nhóm khi đang nợ 100.000đ | — | 409 / 409 | 409 / 409 | — | — | Đạt |
| RP-08 | Extra (không nợ) rời nhóm | — | — | 200 / 200 | — | — | Đạt |
| RP-09 | Trưởng nhóm duy nhất rời nhóm khi còn người khác | 403 / 403 | — | — | — | — | Đạt |
| RP-10 | Nâng Extra lên ADMIN | 200 / 200 | 403 / 403 | 403 / 403 | — | 403 / 403 | Đạt |
| RP-11 | Chuyển quyền Trưởng nhóm cho Admin | 200 / 200; sau đó Admin thành OWNER, Owner cũ thành ADMIN | — | — | — | — | Đạt |
| RP-12 | Trưởng nhóm tự hạ mình xuống MEMBER | 403 / 403 | — | — | — | — | Đạt |
| RP-13 | Xóa nhóm (nhóm chưa có khoản chi) | 200 / 200 | xem RP-14 | 403 / 403 | — | 403 / 403 | Đạt |
| RP-14 | ADMIN xóa nhóm | — | Mong đợi 403. Theo mã nguồn hiện tại là 200 | — | — | — | **Bỏ qua: hạn chế đã biết** (mục 6.4) |

Ô ghi dạng "mong đợi / thực tế". Dấu "—" nghĩa là không áp dụng cho vai trò đó.

---

## 4. Kiểm thử có đối chiếu số liệu

Kết quả mong đợi được **tính tay trước**, rồi so sánh với kết quả của mã nguồn (`MoneySplitCalculator`, `SmartSettlementService`).

| Mã | Dữ liệu đầu vào | Mong đợi (tính tay) | Thực tế | Kết quả |
|---|---|---|---|---|
| NUM-01 | Chia đều 100.000đ cho 3 người | 33.334 / 33.333 / 33.333, tổng 100.000 | 33.334 / 33.333 / 33.333 | Đạt |
| NUM-02 | Chia % 1.000.000đ theo 50 / 30 / 20 | 500.000 / 300.000 / 200.000 | Giống mong đợi | Đạt |
| NUM-03 | Chia % 100.000đ theo 33,33 / 33,33 / 33,34 | 33.330 / 33.330 / 33.340, tổng 100.000 | Giống mong đợi | Đạt |
| NUM-04 | Chia % 300.000đ theo 40 / 30 / 20 (tổng 90%) | Báo lỗi "không bằng 100%" | Báo lỗi đúng nội dung | Đạt |
| NUM-05 | Chia trọng số 2 : 1 : 1 với 400.000đ | 200.000 / 100.000 / 100.000 | Giống mong đợi | Đạt |
| NUM-06 | Chia trọng số 1 : 1 : 1 với 100.000đ | Tổng các phần đúng 100.000 | Tổng đúng 100.000 | Đạt |
| NUM-07 | Chia theo số tiền 100k + 100k + 50k cho khoản 300k | Báo lỗi không khớp. Với 100k + 150k + 50k thì hợp lệ | Đúng cả hai trường hợp | Đạt |
| NUM-08 | Smart Settlement, 4 người: An −300.000, Bình −100.000, Chi +250.000, Dũng +150.000 | 3 giao dịch: An → Chi 250.000; An → Dũng 50.000; Bình → Dũng 100.000. Tổng 400.000 | Giống mong đợi | Đạt |
| NUM-09 | Smart Settlement, 5 người: A −120k, B −80k, C −50k, D +170k, E +80k | Tối đa 4 giao dịch; mỗi người trả/nhận đúng bằng số dư ròng của mình | Đúng với cả 5 người | Đạt |

**Giải thích NUM-08:** nếu mỗi người nợ ai trả riêng người đó, nhóm 4 người có thể cần tới n(n−1)/2 = 6 giao dịch. Thuật toán ghép người nợ nhiều nhất (An, 300k) với người được nhận nhiều nhất (Chi, 250k). An trả Chi 250k, An còn nợ 50k. Tiếp theo ghép An với Dũng (50k), rồi Bình với Dũng (100k). Kết quả còn 3 giao dịch, đúng bằng n − 1.

---

## 5. Kiểm thử ngoại lệ

Mỗi test kiểm tra mã HTTP, thông báo lỗi, và việc **không có dữ liệu rác** được ghi vào CSDL.

| Mã | Nhóm | Đầu vào | Mong đợi | Thực tế | Kết quả |
|---|---|---|---|---|---|
| EX-01 | Đầu vào sai | Khoản chi tổng tiền = 0 | 400, "phải lớn hơn 0", không lưu | Giống mong đợi | Đạt |
| EX-02 | Đầu vào sai | Tổng tiền = −50.000 | 400, không lưu | Giống mong đợi | Đạt |
| EX-03 | Đầu vào sai | Tên khoản chi chỉ có khoảng trắng | 400, không lưu | Giống mong đợi | Đạt |
| EX-04 | Đầu vào sai | Danh sách người tham gia rỗng | 400 | 400 | Đạt |
| EX-05 | Đầu vào sai | Một người xuất hiện 2 lần trong danh sách | 400, "bị trùng" | Giống mong đợi | Đạt |
| EX-06 | Ràng buộc | Chia % tổng 90% | 400, "100%" | Giống mong đợi | Đạt |
| EX-06b | Ràng buộc | Như EX-06, kiểm tra CSDL sau request | Không có khoản chi nào được lưu | 0 bản ghi | Đạt |
| EX-07 | Ràng buộc | Chia theo số tiền, tổng các phần 250k cho khoản 300k | 400, "không khớp" | Giống mong đợi | Đạt |
| EX-07b | Ràng buộc | Như EX-07, kiểm tra CSDL sau request | Không có khoản chi nào được lưu | 0 bản ghi | Đạt |
| EX-08 | Ràng buộc | Chia trọng số có trọng số âm | 400 | 400 | Đạt |
| EX-09 | Quyền truy cập | Người ngoài nhóm tạo khoản chi trong nhóm | 403, không lưu | Giống mong đợi | Đạt |
| EX-10 | Quyền truy cập | Thêm người ngoài nhóm vào danh sách người tham gia | 403, không lưu | Giống mong đợi | Đạt |
| EX-11 | Xác thực | Gọi API không kèm token | 401 | 401 | Đạt |
| EX-12 | Xác thực | Token bị sửa (chữ ký sai) | 401 | 401 | Đạt |
| EX-13 | Lỗi API | Nhóm không tồn tại (id 99.999.999) | 404 | 404 | Đạt |
| EX-14 | Lỗi API | Tham gia nhóm bằng mã mời không tồn tại | 4xx | 4xx | Đạt |

---

## 6. Lỗi đã phát hiện → Nguyên nhân → Cách sửa → Cách kiểm chứng

### 6.1. Test Bảng tin bị đỏ khi chạy cả bộ, nhưng xanh khi chạy riêng (đã sửa)

| | |
|---|---|
| **Hiện tượng** | `GroupBoardControllerTest.pollVotingAnonymousAddOptionAndCloseDeleteFlow` nhận **403 "Access Denied"** khi tạo bình chọn. Lỗi chỉ xảy ra khi chạy toàn bộ test (`mvnw test`). Chạy riêng test này thì đạt |
| **Phân tích** | Nhật ký request cho thấy request bị chặn ngay ở tầng bảo mật (`Handler = null`), không tới được controller. Thử chạy `UserAvatarControllerTest` ngay trước `GroupBoardControllerTest` thì lỗi lặp lại ổn định |
| **Nguyên nhân** | `UserAvatarControllerTest` đặt một `SecurityContext` giả (Mockito mock) vào `SecurityContextHolder` trong `@BeforeEach` nhưng **không dọn lại**. Context giả nằm lại trong ThreadLocal của luồng chạy test. Request MockMvc đầu tiên của lớp test chạy sau đọc phải context giả, không có người dùng hợp lệ nên bị từ chối 403. Sau request đó Spring dọn context, nên các test sau lại chạy bình thường. Vì vậy mỗi lần chỉ có đúng 1 test đỏ |
| **Cách sửa** | Thêm `@AfterEach` gọi `SecurityContextHolder.clearContext()` trong `UserAvatarControllerTest` |
| **Kiểm chứng** | Chạy `-Dtest=UserAvatarControllerTest,GroupBoardControllerTest -Dsurefire.runOrder=reversealphabetical`: trước khi sửa 1 test đỏ, sau khi sửa 0 test đỏ. Chạy toàn bộ: 214 test, 0 lỗi |
| **Bài học** | Lỗi nằm ở cách viết test, không phải ở tính năng Bảng tin. Test nào thay đổi trạng thái dùng chung (ThreadLocal, biến static, cấu hình) đều phải dọn lại sau khi chạy |

### 6.2. Nghi ngờ "khoản chi sai vẫn được lưu": báo động giả, đã phân tích

| | |
|---|---|
| **Hiện tượng** | Phiên bản đầu của EX-06 và EX-07 đếm thấy **1 khoản chi** trong CSDL ngay sau khi API trả 400 |
| **Phân tích mã nguồn** | `ExpenseServiceImpl.createExpense` lưu khoản chi trước rồi mới tính phần chia. Hàm có `@Transactional`, nên khi tính chia lỗi thì toàn bộ bị rollback |
| **Nguyên nhân thật** | Lớp test có `@Transactional`. Transaction của service "nhập" vào transaction của test, nên rollback chỉ xảy ra khi test kết thúc, còn ngay sau request thì bản ghi vẫn nhìn thấy. Đây là **giới hạn của cách viết test**, ứng dụng thật không có lỗi này |
| **Cách xử lý** | Tách phần kiểm tra CSDL sang `ExpenseRollbackNoTxTest`, lớp này **không** có `@Transactional`, nên mỗi request chạy transaction thật như khi chạy app |
| **Kiểm chứng** | EX-06b và EX-07b: 0 khoản chi trong CSDL sau 2 request lỗi |

### 6.3. Các lỗi của chatbot (đã sửa trong lần nâng cấp bot)

| Lỗi | Nguyên nhân trong mã nguồn | Cách sửa | Kiểm chứng |
|---|---|---|---|
| `/chiquy 200k` bị tạo thành khoản chi | So khớp lệnh kiểu "bắt đầu bằng `/chi`" | Tách tên lệnh theo nguyên từ đầu tiên (`BotCommandRegistry`) | `GroupChatBotActionFlowTest.chiquyIsNotTreatedAsChi` |
| Tag `@hung` chọn nhầm Hùng/Hưng; `@an` chọn nhầm "Anh" | Bỏ dấu rồi lấy người khớp đầu tiên trong danh sách | So khớp theo bậc, có dấu trước; trùng nhiều người thì bot hỏi lại | `BotMemberMatcherTest` (7 test) |
| Lệnh bot lỗi làm API gửi tin trả 500 dù tin đã lưu | `@Transactional` bị rollback nhưng exception bị bắt và bỏ qua, sinh ra `UnexpectedRollbackException` | Mỗi lệnh chạy trong transaction riêng, lỗi thì bot trả lời bằng thẻ lỗi | `BotActionServiceTest.failedExecutionIsRecordedAndCreatesNothing` |
| Câu `@bot … 2tr …` tạo luôn khoản chi 2 triệu | Không có bước xác nhận | Thẻ xác nhận + hoàn tác trong 10 phút | `GroupChatBotActionFlowTest.naturalLanguageWithAmountNeedsConfirmation` |
| Tag chính mình tạo ra khoản chi "chia 1 người" | Không kiểm tra trường hợp người trả là người duy nhất chịu tiền | Bot từ chối và hướng dẫn | `GroupChatBotActionFlowTest.taggingOnlyYourselfIsRejected` |

### 6.4. Hạn chế đã biết, chưa sửa: ADMIN xóa được cả nhóm

| | |
|---|---|
| **Hiện tượng** | Theo mã nguồn, `GroupServiceImpl.deleteGroup()` kiểm tra quyền bằng `requireAdmin`, nên ADMIN cũng xóa được nhóm |
| **Mâu thuẫn** | Báo cáo (mục 2.3) ghi chỉ Trưởng nhóm được xóa nhóm |
| **Vì sao chưa sửa** | Màn hình Cài đặt nhóm trên Flutter đang hiện nút Xóa nhóm cho cả OWNER và ADMIN. Nếu chỉ sửa backend thì ADMIN sẽ thấy nút nhưng bấm bị lỗi, đúng loại lỗi "hiển thị sai vai trò" mà giảng viên đã góp ý. Cần sửa đồng thời backend và giao diện |
| **Cách sửa đề xuất** | Đổi `requireAdmin` thành kiểm tra OWNER trong `deleteGroup()`, và chỉ hiện nút Xóa nhóm khi `isOwner` |
| **Kiểm chứng sau khi sửa** | Bỏ `@Disabled` ở test RP-14 (`RolePermissionMatrixTest.adminShouldNotDeleteGroup`); test phải chuyển sang Đạt |

---

## 7. Hạn chế của bộ test hiện tại

- **Chưa có widget test kiểm tra nút hiện/ẩn theo vai trò trên Flutter.** Ma trận ở mục 3 mới kiểm tra backend chặn đúng. Việc giao diện có ẩn đúng nút hay không thuộc phần sửa "hiển thị đúng vai trò", sẽ bổ sung cùng lúc.
- **Test backend chạy trên H2**, không phải PostgreSQL. Một số khác biệt (kiểu dữ liệu, khóa dòng) có thể chưa lộ ra.
- **Chưa đo hiệu năng** (thời gian phản hồi, số người dùng đồng thời). Chưa kiểm thử khi server Render gói Free đang "ngủ" (request đầu tiên chậm khoảng 1 phút).
- **Chưa kiểm thử trên iOS.**
