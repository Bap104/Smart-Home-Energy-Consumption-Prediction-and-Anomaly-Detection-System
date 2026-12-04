# Hướng Dẫn Cài Đặt Trên macOS (Apple Silicon & Intel)

## 1. Yêu cầu hệ thống
- macOS 13 trở lên (hỗ trợ tốt **Apple Silicon M1/M2/M3/M4** `linux/arm64` và Intel `linux/amd64`).
- **Docker Desktop for Mac** (khuyên dùng RAM tối thiểu 4 GB cho Docker VM, 8 GB nếu chạy toàn bộ stack + stream tốc độ cao).
- Docker Compose v2 (`docker compose version`).

---

## 2. Các bước cài đặt

### Bước 1: Kiểm tra Docker
```bash
docker --version
docker compose version
docker info
```

### Bước 2: Di chuyển vào thư mục dự án
```bash
cd /Users/viethoang/Projects/smart-home-energy-system
```

### Bước 3: Tạo tệp `.env` từ mẫu
```bash
cp .env.example .env
```
Mở `.env` và điền mật khẩu bảo mật cho `DB_PASSWORD`, `DB_ROOT_PASSWORD`, `RABBITMQ_PASSWORD`, `GRAFANA_ADMIN_PASSWORD`, `MANAGEMENT_ADMIN_PASSWORD`, `MANAGEMENT_SESSION_SECRET`.
- Nếu máy đang chạy song song hệ thống cũ `debs2014`, đặt các cổng ngoài khác nhau (ví dụ `DB_EXTERNAL_PORT=3307`, `REDIS_EXTERNAL_PORT=6667`, `RABBITMQ_EXTERNAL_PORT=5673`, `RABBITMQ_MANAGEMENT_PORT=15673`, `GRAFANA_PORT=3003`, `MANAGEMENT_PORT=8080`).

### Bước 4: Cấp quyền thực thi cho script (nếu cần)
```bash
chmod +x start.sh stop.sh status.sh stream.sh migrate-db.sh
```

### Bước 5: Build và khởi động hệ thống
```bash
docker compose build
./start.sh
```

### Bước 6: (Tùy chọn) Migration dữ liệu từ database cũ
Nếu bạn muốn sao chép dữ liệu hiện có từ MySQL `ducanh` sang `smarthome_viethoang`:
1. Cấu hình `OLD_DB_HOST`, `OLD_DB_PORT`, `OLD_DB_NAME`, `OLD_DB_USER`, `OLD_DB_PASSWORD` trong `.env`.
2. Chạy:
```bash
./migrate-db.sh
```

### Bước 7: Phát luồng dữ liệu thử nghiệm
```bash
./stream.sh 10.0
```
