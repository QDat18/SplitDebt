# SplitDebt Mock JSON Server (`db.json`)

Dùng **JSON Server (`json-server`)** đọc/ghi trực tiếp vào file `db.json` để chạy demo cục bộ mà **không ảnh hưởng** đến backend Spring Boot (`api/`) hay Flutter (`frontend/`).

## Chạy nhanh

```bash
cd mock-json-server
npm install
npm start
```

Server chạy tại `http://localhost:8081/api` (Android Emulator dùng `http://10.0.2.2:8081/api`).

## Tài khoản demo có sẵn trong `db.json`

- `dat@gmail.com` / `12345678` (Hoàng Quang Đạt — OWNER nhóm `Đà Lạt Trip`)
- `an@gmail.com` / `12345678` (Nguyễn Văn An — OWNER nhóm `Phòng trọ BAV`)
- `duy@gmail.com` / `12345678` (Đặng Trường Duy)

