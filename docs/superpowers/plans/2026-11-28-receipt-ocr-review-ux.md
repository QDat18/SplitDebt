# Cải thiện UX quét hoá đơn: Màn Review ảnh & Bảng xem trước chỉnh sửa được

**Mục tiêu:** Cải thiện trải nghiệm người dùng khi quét hoá đơn (giữ nguyên engine ML Kit + `RuleBasedReceiptParser` hiện tại, không thêm dependency mới, không sửa backend):
1. Sau khi chụp/chọn ảnh, mở **màn Review ảnh** cho phép **xoay 90°** và **cắt gọn vùng hoá đơn** trước khi bấm **Quét** (hoặc **Chụp lại**).
2. Nâng cấp **màn xem trước kết quả** thành **bảng xem trước chỉnh sửa trực tiếp** (`Tên món | SL | Thành tiền`), có ảnh thu gọn để đối chiếu, cho phép sửa từng ô, xoá dòng sai, thêm dòng thiếu và tự tính lại tổng tiền trước khi bấm **Áp dụng**.

---

## Global Constraints
- Không thêm dependency mới trong `pubspec.yaml` (dùng `dart:ui` có sẵn để xoay/cắt ảnh ra file tạm).
- Giữ nguyên `RuleBasedReceiptParser` và các bộ test accuracy hiện có (`receipt_fixtures_test`, `receipt_regression_corpus_test`, `receipt_external_smoke_test`).
- Mỗi mục theo TDD: viết test trước, xác nhận FAIL, cài đặt, xác nhận PASS, một commit. Không push.

---

## U1. Tách `ReceiptScanner` (`pickImage` + `scanFile`) và bộ xử lý xoay/cắt ảnh thuần Dart/Flutter
- Trong `lib/features/expenses/receipt/receipt_scanner.dart`:
  - Thêm `Future<String?> pickImage(ImageSource source)` và `Future<List<String>> scanFile(String imagePath)`.
  - Giữ `scan(ImageSource source)` gọi `pickImage` → `scanFile` để tương thích ngược.
- Tạo `lib/features/expenses/receipt/receipt_image_processor.dart`:
  - Hàm thuần/UI-helper `Future<String> cropAndRotateReceiptImage({required String sourcePath, required int quarterTurns, required Rect normalizedCropRect})` dùng `dart:ui` (`instantiateImageCodec`, `PictureRecorder`, `Canvas`, `ImageByteFormat.png`) ghi ra file tạm trong `Directory.systemTemp` (nếu `quarterTurns % 4 == 0` và `normalizedCropRect == Rect.fromLTWH(0, 0, 1, 1)` thì trả thẳng `sourcePath` để không tốn thời gian).
- **Test (`test/receipt_image_processor_test.dart`):**
  - Không xoay + crop toàn phần → trả về đúng `sourcePath`.
  - Xoay 1 lần (90°) trên ảnh test 40×20 → file xuất ra có kích thước 20×40.
  - Crop 50% vùng giữa trên ảnh 40×20 → file xuất ra có kích thước 20×10.

## U2. Màn Review ảnh trước khi quét (`ReceiptImageReviewScreen`)
- Tạo `lib/features/expenses/receipt/receipt_image_review_screen.dart`:
  - Hiển thị ảnh đã chụp/chọn với khung cắt (4 góc kéo điều chỉnh vùng chọn, mặc định toàn ảnh `0..1`), nút **Xoay 90°**, nút **Đặt lại**, nút **Chụp/Chọn lại** (trả về action chọn lại) và nút chính **Quét hoá đơn** (gọi `cropAndRotateReceiptImage` và trả đường dẫn ảnh đã xử lý).
- **Test (`test/receipt_image_review_screen_test.dart`):**
  - Hiển thị đủ các nút điều khiển (`Xoay`, `Đặt lại`, `Chọn lại`, `Quét hoá đơn`).
  - Bấm `Xoay` cập nhật trạng thái góc xoay; bấm `Quét hoá đơn` trả về kết quả đường dẫn ảnh.

## U3. Bảng xem trước kết quả chỉnh sửa được (`ReceiptPreviewSheet`)
- Nâng cấp `lib/features/expenses/receipt/receipt_preview_sheet.dart`:
  - Chuyển sang `StatefulWidget`, nhận thêm `String? imagePath` (tuỳ chọn, để hiện ảnh thu gọn có thể bấm phóng to đối chiếu).
  - Hiển thị danh sách món theo dạng **bảng 3 cột (`Tên món | SL | Thành tiền`)** + nút xoá dòng ở cuối mỗi hàng và nút **`+ Thêm món`** bên dưới bảng.
  - Khi người dùng sửa tên / SL / thành tiền, thêm hoặc xoá dòng:
    - Cập nhật `ParsedReceipt` tạm thời ngay lập tức.
    - Tự tính lại `AppliedReceipt.totalAmount` trên nút **Áp dụng** và tự cập nhật/ẩn cảnh báo lệch tổng so với `receipt.totalAmount` trên hoá đơn.
  - Cho phép trả về kết quả đã chỉnh sửa (`ReceiptPreviewResult(action, editedReceipt)` hoặc cập nhật `ReceiptPreviewSheet.show`).
- **Test (`test/receipt_preview_sheet_test.dart`):**
  - Hiển thị bảng các cột `Tên món`, `SL`, `Thành tiền` với dữ liệu ban đầu.
  - Sửa thành tiền một món → tổng trên nút Áp dụng cập nhật theo đúng giá trị mới.
  - Xoá một dòng → dòng biến mất và tổng tiền giảm tương ứng.
  - Bấm `+ Thêm món` → thêm hàng mới nhập được tên & giá, tổng tiền tăng tương ứng.

## U4. Nối luồng mới vào `ReceiptFlow` & `CreateExpenseScreen`
- Trong `lib/features/expenses/receipt/receipt_flow.dart`:
  - Đổi luồng `run(...)`:
    1. `_pickSourceSheet` → `activeScanner.pickImage(source)`
    2. Mở `ReceiptImageReviewScreen` (nếu chọn lại → quay lại bước 1; nếu huỷ → dừng)
    3. `onScanningChanged(true)` → `activeScanner.scanFile(reviewedPath)` → `activeParser.parse(rows)`
    4. Mở `ReceiptPreviewSheet` với `receipt` + `imagePath: reviewedPath`
    5. Nếu người dùng chọn `use` → áp dụng `editedReceipt` đã chỉnh sửa qua `ReceiptApplier.apply(editedReceipt, DateTime.now())` (có xác nhận thay thế nếu form đã có món).
- **Test (`test/receipt_flow_test.dart`):**
  - Kiểm tra luồng chọn ảnh → review ảnh → quét → sửa trong bảng xem trước → trả về `AppliedReceipt` mang đúng món đã sửa.

## Kiểm tra cuối
- `cd frontend; flutter analyze` 0 error.
- `cd frontend; flutter test -j 1` PASS toàn bộ.
- Cập nhật `docs/PROGRESS.md`. Không push.

