# Kiến Trúc Hệ Thống Mới (`smart-home-energy-system`)

## 1. Mục tiêu thiết kế
`smart-home-energy-system` được xây dựng lại hoàn toàn độc lập tại `/Users/viethoang/Projects/smart-home-energy-system`, kế thừa 100% logic nghiệp vụ, thuật toán, mô hình dự đoán, thuật toán phát hiện bất thường, cấu trúc message Thrift, quy ước Redis key và schema 7 bảng MySQL từ hệ thống gốc `debs2014`, đồng thời khắc phục toàn bộ hạn chế về mạng, bảo mật cấu hình, build đa nền tảng và vận hành.

---

## 2. Sơ đồ kiến trúc tổng thể

```mermaid
flowchart LR
    CSV["data/house-0.csv"] --> Sender["sender (Java 17)"]
    Sender -->|"TMeasurement (Thrift Binary)\nExchange: measurement (fanout)"| RMQ["RabbitMQ 3"]
    RMQ -->|"Queue: measurement"| Agg["aggregator (Java 17)"]
    RMQ -->|"Queue: measurementToCheckAnomaly"| Anom["anomaly-detection (Java 17)"]

    Agg -->|"TPlugAvgMeasurement\nExchange: plugAvgMeasurement"| RMQ
    Agg -->|"THouseAvgMeasurement\nExchange: houseAvgMeasurement"| RMQ
    Agg -->|"Batch 15s (SET)"| Redis["Redis 7 (AOF, :6379)"]
    Agg -->|"Batch 15s (UPSERT)"| MySQL["MySQL 8.0 (smarthome_viethoang)"]

    RMQ -->|"Queues: houseAvgMeasurement,\nplugAvgMeasurement"| Pred["predictor (Java 17)\nDEBS 2014 WA"]
    RMQ -->|"Queue: houseAvgMeasurementMangal"| Mangal["predictor-mangal (Java 17)\nMangal WA+"]

    Pred -->|"MGET 30 ngày"| Redis
    Pred -->|"UPSERT 15s"| MySQL
    Pred -->|"housePrediction / plugPrediction"| RMQ

    Mangal -->|"MGET 30 ngày"| Redis
    Mangal -->|"UPSERT 15s"| MySQL

    MySQL -->|"Đọc house & config"| ARIMA["arima-worker (Python 3.11)\npmdarima 2.0.4"]
    ARIMA -->|"Merge 3 bước dự báo"| MySQL

    Anom -->|"Log JSON sự kiện"| Logs["logs/anomaly-detection.log"]

    MySQL --> Grafana["Grafana (Tiếng Việt)"]
    MySQL --> Portal["management-ui (FastAPI)\nCổng quản trị Tiếng Việt"]
    Redis --> Portal
    RMQ -->|"Management HTTP API"| Portal
    Logs --> Portal
```

---

## 3. Các cải tiến kỹ thuật mà không thay đổi nghiệp vụ

1. **Loại bỏ hoàn toàn `network_mode: host` và IP/mật khẩu cứng**:
   - Toàn bộ 11 service chạy chung trên một Docker bridge network (`debs2014-net` trong `docker-compose.yml`, tên mạng cấu hình qua `DOCKER_NETWORK` để chạy độc lập và không xung đột nếu hệ thống cũ đang chạy).
   - Mọi kết nối nội bộ dùng tên service (`mysql`, `redis`, `rabbitmq`, `grafana`, `management-ui`) và cổng nội bộ chuẩn (`3306`, `6379`, `5672`, `15672`, `3000`).
2. **Multi-module Maven + Multi-stage Dockerfile đa kiến trúc (`linux/arm64` & `linux/amd64`)**:
   - Tổ chức `common-lib` và 5 Java service thành các Maven module chuẩn trong dự án mới, không dùng `.m2` cũ hay `.jar` biên dịch sẵn.
   - Mỗi Java Dockerfile dùng `maven:3.9-eclipse-temurin-17` (compile với `--release 8` / Java 17 compatible) ở build stage và `eclipse-temurin:17-jre` ở runtime stage — hỗ trợ chính thức cả Apple Silicon (`arm64`) và Windows/Linux (`amd64`).
3. **Cơ chế Retry kết nối lúc khởi động & Healthcheck**:
   - MySQL, Redis, RabbitMQ, Grafana và Management UI đều có `healthcheck` trong `docker-compose.yml`.
   - `SqlDao`, `RedisClient`, `RabbitMQNotifier`, `RabbitMQWatcher` và `arima-worker` đều bổ sung retry kết nối với backoff khi khởi động để xử lý lỗi tạm thời.
4. **An toàn luồng trong `AggregationModel`**:
   - Dùng `ConcurrentHashMap.compute` theo `TStateKey` để cộng dồn `sumLoad` và `count` nguyên tử, tránh mất cập nhật giữa 32 thread xử lý đồng thời mà vẫn giữ nguyên công thức `avgLoad = sumLoad / count`.
5. **Cơ chế ghi log có cấu trúc cho Worker & Anomaly Detection**:
   - Tất cả worker ghi log qua Log4j / Python logging ra cả `stdout` và thư mục `./logs/<service>.log` (mounted volume).
   - `management-ui` đọc trực tiếp JSON sự kiện bất thường từ `logs/anomaly-detection.log` mà không làm thay đổi schema 7 bảng MySQL.
6. **Web Management Portal & Grafana hoàn toàn bằng tiếng Việt**:
   - Grafana: Provision tự động datasource `MySQL-SmartHome` (UID cố định) và dashboard tiếng Việt đầy đủ nhóm chỉ số.
   - Management Portal (`management-ui`): Backend FastAPI + giao diện web hiện đại tiếng Việt với xác thực session/cookie, theo dõi 10 thành phần thực tế, kiểm tra 7 bảng MySQL, so sánh dự đoán, tra cứu Redis key an toàn, quản lý Sender (`checkpoint`, `DEBS_SPEEDUP`), chỉnh sửa an toàn `arima_params`, theo dõi sự kiện Anomaly Detection và nhật ký thao tác quản trị.

---

## 4. Cổng nội bộ và cổng truy cập máy chủ (mặc định cấu hình qua `.env`)

| Service | Host nội bộ | Cổng nội bộ | Biến cổng máy chủ | Giá trị gợi ý `.env.example` |
|---|---|---|---|---|
| MySQL 8.0 | `mysql` | `3306` | `DB_EXTERNAL_PORT` | `3306` (hoặc `3307` nếu chạy song song với hệ thống cũ) |
| Redis 7 Alpine | `redis` | `6379` | `REDIS_EXTERNAL_PORT` | `6666` (theo quy định Prompt Mục 8 & 10.3) |
| RabbitMQ AMQP | `rabbitmq` | `5672` | `RABBITMQ_EXTERNAL_PORT` | `5672` |
| RabbitMQ Management | `rabbitmq` | `15672` | `RABBITMQ_MANAGEMENT_PORT` | `15672` |
| Grafana | `grafana` | `3000` | `GRAFANA_PORT` | `3002` |
| Management Portal | `management-ui` | `8000` | `MANAGEMENT_PORT` | `8080` |
