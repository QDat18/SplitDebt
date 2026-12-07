# Hướng dẫn cài SplitDebt lên iPhone (macOS + Xcode)

Tài liệu này hướng dẫn build và cài đặt bản native **SplitDebt** (`vn.hvnh.splitdebt`) lên iPhone thật từ máy **macOS** có cài **Xcode**.

---

## Yêu cầu chuẩn bị
- Máy **macOS** đã cài **Xcode**, **CocoaPods** (`sudo gem install cocoapods` hoặc `brew install cocoapods`) và **Flutter SDK**.
- **iPhone** (iOS ≥ 15.0) + cáp kết nối sang máy Mac.
- Tài khoản **Apple ID** (Apple ID thường ký miễn phí được tối đa 7 ngày/lần; tài khoản Apple Developer \$99/năm ký 1 năm + hỗ trợ APNs Push Notification + TestFlight).

---

## Bước 1: Đồng bộ code & file cấu hình riêng từ máy Windows
Trên máy Mac, clone/pull nhánh `dev2-dat`, sau đó chép thủ công 2 file không nằm trong Git sang đúng vị trí:

1. `frontend/.env` (bổ sung đầy đủ các biến `FIREBASE_IOS_*` từ cấu hình Firebase iOS).
2. `frontend/ios/Runner/GoogleService-Info.plist` (đã tải sẵn cho app iOS `vn.hvnh.splitdebt` thuộc project `splitdebt-hvnh-dat`).

> **Lưu ý:** Tuyệt đối không commit `frontend/.env` hoặc `GoogleService-Info.plist` lên Git.

---

## Bước 2: Chạy script chuẩn bị iOS (ML Kit + CocoaPods)
Mở Terminal tại thư mục `frontend/` trên máy Mac và chạy:

```bash
bash ios/setup_ios.sh
```

Script này sẽ tự động:
- Bật Swift Package Manager (`flutter config --enable-swift-package-manager`) cho ML Kit.
- Chạy `flutter pub get`.
- Tải model nhận diện chữ `LatinOCRResources.bundle` vào `ios/Runner/mlkit/`.
- Chạy `cd ios && pod install --repo-update`.

---

## Bước 3: Mở Xcode & cấu hình ký ứng dụng (Signing)
Mở workspace Xcode (lưu ý mở `.xcworkspace`, không mở `.xcodeproj`):

```bash
open ios/Runner.xcworkspace
```

Trong Xcode:
1. Chọn target **Runner** → tab **Signing & Capabilities**.
2. Chọn **Team** là Apple ID của bạn (hoặc tài khoản Apple Developer).
3. Kiểm tra **Bundle Identifier** là `vn.hvnh.splitdebt`.
4. Kiểm tra `GoogleService-Info.plist` đã có trong cây thư mục `Runner` (nếu chưa thấy trên thanh bên trái Xcode: chuột phải `Runner` → **Add Files to "Runner"...** → chọn `ios/Runner/GoogleService-Info.plist`, tick **Copy items if needed** / add vào target **Runner**).
5. **Nếu dùng Apple ID miễn phí:** nếu Xcode báo lỗi capability **Push Notifications** không hỗ trợ gói miễn phí, tạm bỏ capability *Push Notifications* trong Signing & Capabilities để cài chạy thử các tính năng chính.

---

## Bước 4: Cài lên iPhone thật
1. Cắm iPhone vào máy Mac, bấm **Tin cậy (Trust)** trên iPhone.
2. Bật Chế độ nhà phát triển trên iPhone: **Cài đặt → Quyền riêng tư & Bảo mật → Chế độ nhà phát triển (Developer Mode)** → Khởi động lại nếu được hỏi.
3. Chạy lệnh build & cài bản release (thay `<API_BASE_URL>` bằng URL backend deploy hoặc IP LAN máy chạy backend):

```bash
flutter run --release --dart-define=API_BASE_URL=https://<backend-domain>/api
```

*(Ví dụ chạy nội bộ cùng Wi-Fi: `--dart-define=API_BASE_URL=http://192.168.1.10:8081/api`).*

---

## Bước 5: Tin cậy chứng chỉ nhà phát triển trên iPhone
Lần đầu mở app trên iPhone (nếu dùng Apple ID cá nhân), vào:
**Cài đặt → Cài đặt chung → Quản lý VPN & Thiết bị (VPN & Device Management)** → chọn Apple ID của bạn → bấm **Tin cậy (Trust)**.

> **Ghi chú:** Với Apple ID miễn phí, app có hiệu lực 7 ngày; hết 7 ngày chỉ cần cắm lại máy Mac chạy `flutter run --release ...` để gia hạn mà không mất dữ liệu trên server.

