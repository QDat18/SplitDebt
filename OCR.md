# Kế hoạch triển khai tính năng Quét Hóa Đơn (OCR)

**Trạng thái:** Bản thảo phương án kiến trúc
**Ngày chốt:** 07/10/2026

---

## 1. Luồng xử lý tổng thể (Architecture Flow)

Luồng hoạt động sẽ đi từ lúc người dùng thao tác trên điện thoại cho đến khi tự động điền vào Form chia tiền:

`Flutter (Chụp/Chọn ảnh hóa đơn)` $\rightarrow$ `Multipart Request` $\rightarrow$ `Spring Boot` $\rightarrow$ `OcrController` $\rightarrow$ `OcrService` $\rightarrow$ `GoogleVisionClient` $\rightarrow$ `Google Cloud Vision API (DOCUMENT_TEXT_DETECTION)` $\rightarrow$ `Raw OCR + Tọa độ text` $\rightarrow$ `ReceiptParserService` $\rightarrow$ `JSON có cấu trúc` $\rightarrow$ `Flutter Auto-fill (Tab "Chia theo món")`.

---

## 2. Giải pháp AI / Công nghệ lựa chọn

Sử dụng **Google Cloud Vision API** với mode **`DOCUMENT_TEXT_DETECTION`**.
*   **Lý do:** Khác với OCR text đơn giản (nhận diện text ngẫu nhiên rời rạc), `DOCUMENT_TEXT_DETECTION` được Google tối ưu đặc biệt cho văn bản dày đặc dạng tài liệu (hóa đơn, sách, báo...). API này trả về phản hồi theo cấu trúc không gian cực kỳ chi tiết: `Page` $\rightarrow$ `Block` $\rightarrow$ `Paragraph` $\rightarrow$ `Word`, kết hợp với tọa độ bounding box. Điều này vô cùng quan trọng để gióng hàng ngang giữa "Tên món ăn" và "Giá tiền" trên một hóa đơn.
*   **Chi phí:** Google Cloud Vision cung cấp **1.000 requests miễn phí / tháng**. Mức này hoàn toàn dư dả cho việc test, phát triển và demo đồ án. 
*   **Yêu cầu kỹ thuật:** Cần tạo Project trên Google Cloud, **bật Billing** và kích hoạt API Vision. Tải Service Account Key (JSON) đưa vào biến môi trường của Backend.

---

## 3. Phân chia trách nhiệm (Separation of Concerns - Backend)

Backend cần tuân thủ nguyên tắc Single Responsibility (Đơn nhiệm) để dễ bảo trì và test:

1.  **`OcrController`**: Điểm đón request HTTP. Chỉ nhận `MultipartFile` từ Flutter và gọi xuống Service, sau đó bọc kết quả trả về `ResponseEntity`. Không chứa logic nghiệp vụ.
2.  **`OcrService`**: Đóng vai trò nhạc trưởng (Orchestrator). Nhận file, gọi Client quét chữ, sau đó đẩy text cho Parser xử lý.
3.  **`GoogleVisionClient`**: Chịu trách nhiệm thuần túy về việc kết nối mạng và giao tiếp với Google Cloud Vision API. Khởi tạo credentials và nhận về chuỗi Raw OCR text (kèm tọa độ).
4.  **`ReceiptParserService`**: Trái tim của logic xử lý. Chuyên thực hiện các phép Regex, gióng tọa độ, tìm kiếm các pattern quen thuộc (như "Thành tiền", "Total", tiền tệ) để bóc tách thành tên món ăn, số lượng, đơn giá và tổng hóa đơn.

---

## 4. Trải nghiệm người dùng (UX) và Tích hợp Frontend

*   **Không tự động lưu (No Auto-save):** Dữ liệu OCR đôi khi có thể nhận diện sai một vài ký tự do hóa đơn mờ nhòe. Do đó, sau khi Backend trả JSON về, **không tự động gọi `ExpenseController` để lưu ngay lập tức**.
*   **Kiểm duyệt trước khi chốt:** Frontend (Flutter) sẽ lấy JSON này và tự động điền (Auto-fill) vào giao diện tạo chi tiêu (Tab "Chia theo món"). Người dùng có quyền xem lại, kiểm tra, chỉnh sửa (thêm/xóa/sửa món, chia người) rồi bấm nút "Tạo khoản chi" như bình thường.

---

## 5. Chuẩn hóa Hợp đồng Dữ liệu (DTO Contract)

Kết quả cuối cùng mà Backend (sau khi Parser xử lý xong) trả về cho Flutter phải có cấu trúc JSON rõ ràng như sau:

```json
{
  "storeName": "Haidilao",
  "receiptDate": "2026-10-07",
  "totalAmount": 320000,
  "items": [
    {
      "name": "Thịt bò ba chỉ",
      "quantity": 2,
      "unitPrice": 120000,
      "totalPrice": 240000
    },
    {
      "name": "Nước lẩu Thái",
      "quantity": 1,
      "unitPrice": 80000,
      "totalPrice": 80000
    }
  ]
}
```
