# SplitDebt (Xén Nợ)

Ứng dụng di động chia tiền nhóm. Mọi người ghi khoản chi, ứng dụng tính ai nợ ai và gộp các khoản nợ chéo để cả nhóm phải chuyển khoản ít lần hơn.

## Chức năng

- Chia khoản chi đều, theo số tiền, phần trăm, trọng số hoặc từng món
- Gộp nợ trong nhóm. Người nợ báo đã trả, người nhận xác nhận
- Khoản chi lặp lại, quỹ nhóm và gom đơn đặt chung
- Chat nhóm với bot nhận lệnh ghi khoản chi
- Cảnh báo quá hạn, vượt ngân sách và khoản chi bất thường
- Thống kê, xuất PDF, thông báo đẩy

## Gộp nợ thế nào

Hệ thống tính số dư của từng người rồi chia thành hai nhóm, đang nợ và được nợ. Mỗi bước ghép người nợ nhiều nhất với người được nợ nhiều nhất, lặp tới khi mọi số dư về 0. Tiền tính bằng `BigDecimal` để không lệch do làm tròn. Mã nằm trong [`SmartSettlementService`](api/src/main/java/com/splitdebt/api/service/SmartSettlementService.java).

## Công nghệ

| Phần | Dùng |
|---|---|
| Ứng dụng | Flutter, Riverpod, Dio, Firebase Messaging |
| API | Java 21, Spring Boot 3.3, Spring Security, JWT |
| Dữ liệu | PostgreSQL trên Supabase |

## Chạy trên máy

```bash
git clone https://github.com/QDat18/SplitDebt.git
cd SplitDebt
```

Chạy API trước (cổng 8081), sau đó chạy ứng dụng. Mỗi phần có hướng dẫn riêng:

- [API](api/README.md)
- [Ứng dụng Flutter](frontend/README.md)
- [Kiểm thử](docs/testing) và [triển khai backend](docs/backend-deploy.md)

## Nhóm thực hiện

[QDat18](https://github.com/QDat18), [KhiemHG](https://github.com/KhiemHG), [PhanQuangHuy2310](https://github.com/PhanQuangHuy2310) và [QuangDuy2005](https://github.com/QuangDuy2005). Dự án làm cho môn Lập trình di động, Học viện Ngân hàng.
