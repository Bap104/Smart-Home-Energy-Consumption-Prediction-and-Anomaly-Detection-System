# Hướng Dẫn Vận Hành Hệ Thống (`RUN_PROJECT.md`)

## 1. Khởi động toàn bộ hệ thống
- macOS / Linux: `./start.sh`
- Windows: `.\start.ps1` hoặc `start.bat`

## 2. Phát luồng dữ liệu từ `house-0.csv`
- macOS / Linux: `./stream.sh [he_so_toc_do]` (ví dụ `./stream.sh 10.0` hoặc `./stream.sh 100.0`)
- Windows: `.\stream.ps1 -Speedup 10.0` hoặc `stream.bat 10.0`
- Nhấn `Ctrl+C` bất kỳ lúc nào để tạm dừng; `checkpoint` được lưu mỗi 1 giây vào bảng `config` của MySQL. Lần chạy tiếp theo sẽ tự động đọc tiếp từ vị trí `checkpoint`.

## 3. Theo dõi trạng thái & số liệu
- Qua CLI: `./status.sh` (macOS) hoặc `.\status.ps1` (Windows).
- Qua **Web Management Portal** (Tiếng Việt): `http://localhost:<MANAGEMENT_PORT>` (mặc định `8080`).
- Qua **Grafana Dashboard** (Tiếng Việt): `http://localhost:<GRAFANA_PORT>` (mặc định `3002` hoặc `3003`).
- Qua **RabbitMQ Management**: `http://localhost:<RABBITMQ_MANAGEMENT_PORT>` (mặc định `15672`).

## 4. Xem log các service
```bash
docker compose logs -f aggregator
docker compose logs -f predictor
docker compose logs -f predictor-mangal
docker compose logs -f arima-worker
docker compose logs -f anomaly-detection
```
Hoặc xem trực tiếp các tệp log trong thư mục `./logs/` hoặc trên tab **8. Nhật ký & Kiểm toán** của Web Management Portal.

## 5. Dừng hệ thống an toàn
- macOS / Linux: `./stop.sh`
- Windows: `.\stop.ps1` hoặc `stop.bat`
- Lệnh dừng chỉ gọi `docker compose --profile sender down`, **không xóa volume** (`mysql-data`, `redis-data`, `rabbitmq-data`, `grafana-data`).
