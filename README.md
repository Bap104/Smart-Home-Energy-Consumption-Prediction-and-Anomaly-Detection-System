# Hệ Thống Quản Lý Năng Lượng Nhà Thông Minh (`smart-home-energy-system`)

Hệ thống xử lý dữ liệu năng lượng Smart Home theo thời gian thực (Streaming, Aggregation, Time-Series Forecasting & Anomaly Detection), được xây dựng lại hoàn chỉnh, độc lập và đa nền tảng (macOS Apple Silicon/Intel & Windows 10/11) dựa trên 100% logic nghiệp vụ và thuật toán của dự án gốc `debs2014`.

---

## 1. Mục đích và Chức năng chính
- **Phát luồng dữ liệu thời gian thực (`sender`)**: Đọc tập tin `data/house-0.csv` (5.49 triệu bản ghi), lọc công suất tức thời (`property == 1`), hỗ trợ `checkpoint` lưu mỗi 1 giây và hệ số tăng tốc `DEBS_SPEEDUP`.
- **Tổng hợp cửa sổ thời gian (`aggregator`)**: Gom nhóm theo cửa sổ cố định **5 phút** (`slice = floor(timestamp / 300)`), tính công suất trung bình cho từng ổ cắm (`plug`) và từng ngôi nhà (`house`), phát thông điệp Thrift qua RabbitMQ và lưu batch mỗi 15 giây vào MySQL & Redis.
- **Dự báo DEBS 2014 WA (`predictor`)**: Truy vấn lịch sử 30 ngày cùng khung giờ trong Redis (`slice + 2 - i * 288`), tính median và dự báo `slice + 2` theo công thức `(avgLoad + median) / 2`.
- **Dự báo Mangal Adaptive WA+ (`predictor-mangal`)**: Tự thích nghi trọng số `weight` (`INITIAL_WEIGHT = 0.5`, `LAMBDA = 2.0`, giới hạn `[0, 1]`) giữa tải hiện tại và trung vị lịch sử 30 ngày.
- **Dự báo ARIMA (`arima-worker`)**: Dịch vụ Python (`pmdarima`) huấn luyện cho `house_id` 0..39 khi đủ >= 4 điểm hoàn chỉnh, cập nhật tăng dần mỗi 1 phút, retrain mỗi 15 phút và dự báo 3 bước (`max_slice + 1..3`).
- **Phát hiện bất thường (`anomaly-detection`)**: Duy trì cửa sổ trượt **1 giờ (3600 giây)** bằng thuật toán hai heap `MedianContainer`, phát hiện thay đổi tỷ lệ ổ cắm vượt `globalMedian` và ghi log JSON sự kiện.
- **Grafana Dashboard Tiếng Việt**: Tự động provision datasource MySQL và dashboard trực quan hóa công suất thực tế, 3 mô hình dự báo, sai số MAE và chi tiết ổ cắm.
- **Web Management Portal Tiếng Việt**: Cổng quản trị tập trung giám sát 10 thành phần thực tế, 7 bảng MySQL, Redis cache, RabbitMQ, điều chỉnh Sender/checkpoint, cấu hình `arima_params`, theo dõi sự kiện Anomaly Detection và nhật ký kiểm toán.

---

## 2. Công nghệ & Các Service Docker

| Service Docker | Công nghệ | Cổng nội bộ | Cổng ngoài (`.env`) |
|---|---|---|---|
| `mysql` | `mysql:8.0` | `3306` | `DB_EXTERNAL_PORT` (3307) |
| `redis` | `redis:7-alpine` (AOF) | `6379` | `REDIS_EXTERNAL_PORT` (6666) |
| `rabbitmq` | `rabbitmq:3-management` | `5672`, `15672` | `RABBITMQ_EXTERNAL_PORT`, `RABBITMQ_MANAGEMENT_PORT` |
| `grafana` | `grafana/grafana:latest` | `3000` | `GRAFANA_PORT` |
| `management-ui` | Python 3.11 + FastAPI | `8000` | `MANAGEMENT_PORT` (8080) |
| `sender` | Java 17 + Maven Shade + Thrift | — | (profile `sender`) |
| `aggregator` | Java 17 + Maven Shade + Jedis | — | — |
| `predictor` | Java 17 + Maven Shade + Jedis | — | — |
| `predictor-mangal` | Java 17 + Maven Shade + Jedis | — | — |
| `arima-worker` | Python 3.11 + `pmdarima 2.0.4` | — | — |
| `anomaly-detection` | Java 17 + Guava `TreeMultiset` | — | — |

---

## 3. Cấu trúc thư mục

```text
smart-home-energy-system/
├── docker-compose.yml
├── .env.example
├── .gitignore / .gitattributes
├── start.sh / stop.sh / status.sh / stream.sh / migrate-db.sh
├── start.ps1 / start.bat / stop.ps1 / stop.bat / status.ps1 / status.bat / stream.ps1 / stream.bat / migrate-db.ps1
├── common-lib/                 # Thư viện Java dùng chung (Thrift, RabbitMQ, MySQL, Redis, Batch)
├── sender/                     # Module 1: Phát stream từ CSV
├── aggregator/                 # Module 2: Tổng hợp cửa sổ 5 phút
├── predictor/                  # Module 3: Dự báo DEBS 2014 WA
├── predictor-mangal/           # Module 4: Dự báo Mangal Adaptive WA+
├── arima-worker/               # Module 5: Dự báo ARIMA (Python pmdarima)
├── anomaly-detection/          # Module 6: Phát hiện bất thường (MedianContainer 3600s)
├── management-ui/              # Web Management Portal hoàn toàn bằng tiếng Việt
├── grafana/provisioning/       # Tự động cấu hình Datasource & Dashboard tiếng Việt
├── database/                   # init.sql (7 bảng chuẩn) và backup/migration
├── data/house-0.csv            # Dataset nguyên bản từ dự án gốc
├── logs/                       # Log hoạt động các worker và sự kiện anomaly
├── tests/                      # Bộ kiểm thử unit, integration và E2E
└── docs/                       # Tài liệu kiến trúc, dữ liệu, cài đặt, vận hành & kiểm thử
```

---

## 4. Cài đặt & Khởi chạy nhanh

1. **Sao chép cấu hình môi trường**:
   - macOS/Linux: `cp .env.example .env`
   - Windows: `Copy-Item .env.example .env`
   *(Cập nhật mật khẩu trong `.env` trước khi chạy).*
2. **Build & Khởi động hệ thống**:
   - macOS/Linux: `docker compose build && ./start.sh`
   - Windows: `docker compose build; .\start.ps1`
3. **(Tùy chọn) Migration dữ liệu từ database cũ `ducanh`**:
   - macOS/Linux: `./migrate-db.sh`
   - Windows: `.\migrate-db.ps1`
4. **Phát luồng dữ liệu**:
   - macOS/Linux: `./stream.sh 10.0`
   - Windows: `.\stream.ps1 -Speedup 10.0`
5. **Truy cập giao diện**:
   - Web Management Portal: `http://localhost:<MANAGEMENT_PORT>`
   - Grafana Dashboard: `http://localhost:<GRAFANA_PORT>`
   - RabbitMQ Management: `http://localhost:<RABBITMQ_MANAGEMENT_PORT>`
6. **Kiểm tra trạng thái & Dừng hệ thống**:
   - Kiểm tra: `./status.sh` hoặc `.\status.ps1`
   - Dừng an toàn: `./stop.sh` hoặc `.\stop.ps1`

---

## 5. Tài liệu chi tiết
- [Phân tích hệ thống gốc](docs/ANALYSIS_OLD_SYSTEM.md)
- [Kiến trúc hệ thống mới](docs/ARCHITECTURE.md)
- [Luồng dữ liệu chi tiết](docs/DATA_FLOW.md)
- [Thiết kế Database & Migration](docs/DATABASE.md)
- [Hướng dẫn cài đặt trên macOS](docs/INSTALL_MACOS.md)
- [Hướng dẫn cài đặt trên Windows](docs/INSTALL_WINDOWS.md)
- [Hướng dẫn vận hành](docs/RUN_PROJECT.md)
- [Xử lý sự cố](docs/TROUBLESHOOTING.md)
- [Báo cáo kiểm thử thực tế](docs/TEST_REPORT.md)
