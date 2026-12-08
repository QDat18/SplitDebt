# Kế hoạch tính năng: Bảng tin & Bình chọn nhóm (Group Board)

## 1. Mục tiêu
Xây dựng không gian **Bảng tin & Bình chọn** kiểu Google Classroom Stream + Telegram Poll trong từng nhóm SplitDebt, đồng thời sắp xếp lại `GroupDetailScreen` để không làm rối phần hiển thị Chi tiêu.

## 2. Backend (`api`)
- **Entities**: `GroupPost` (`ANNOUNCEMENT` | `POLL`), `GroupPostOption`, `GroupPostVote`, `GroupPostComment`, `GroupPostAck`.
- **API (`/api/groups/{groupId}/board`)**:
  - `GET`: Lấy danh sách bài đăng (`pinned DESC, createdAt DESC`) kèm lựa chọn, số phiếu, danh sách người vote (ẩn nếu `anonymous`), ack, bình luận.
  - `POST`: Tạo thông báo hoặc bình chọn; gửi `Notification` + FCM Push (`GROUP_BOARD_POST`) cho thành viên khác trong nhóm; tự đăng thẻ tóm tắt vào Chat nhóm.
  - `POST /{postId}/vote`, `POST /{postId}/options`, `POST /{postId}/ack`, `POST /{postId}/comments`.
  - `PATCH /{postId}/pin`, `PATCH /{postId}/close`, `DELETE /{postId}`.
- **Tests**: `GroupBoardControllerTest` kiểm thử luồng tạo, vote single/multiple, ẩn danh, comment, phân quyền pin/close/delete, và notification.

## 3. Frontend (`frontend`)
- **Sắp xếp lại `GroupDetailScreen`**:
  - Thêm `initialTab` để hỗ trợ deep-link từ Push Notification.
  - Segmented Control 4 tab gọn: `Chi tiêu` (0) | `Bảng tin` (1) | `Số dư` (2) | `Thành viên` (3) — giữ tab `Chi tiêu` sạch sẽ hoàn toàn.
  - Hiển thị banner mỏng 1 dòng dưới quick-actions khi nhóm có bài ghim / vote đang mở (chạm vào nhảy sang tab `Bảng tin`).
- **UI Bảng tin (`GroupBoardTab`)**:
  - Thanh tạo bài nhanh + modal tạo Thông báo hoặc Bình chọn (chọn nhiều, ẩn danh, tự thêm lựa chọn, hạn chót).
  - Thẻ Thông báo & Thẻ Bình chọn có thanh % trực quan, thả Đã xem, bình luận kiểu Classroom, và nút **Tạo khoản chi** từ kết quả vote.
- **Deep-link**: `PushNotificationService` xử lý `GROUP_BOARD_POST` mở thẳng `GroupDetailScreen(..., initialTab: 1)`.
- **Tests**: Widget & model tests cho `GroupBoardTab` và `GroupBoardPost`.

