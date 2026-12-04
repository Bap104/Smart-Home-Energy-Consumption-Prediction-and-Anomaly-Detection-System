# Báo Cáo Kiểm Thử Thực Tế (`TEST_REPORT.md`)

**Ngày kiểm thử:** 2026-12-04  
**Môi trường thực tế:** macOS (MacBook Pro Apple Silicon `arm64`), Docker Desktop (Docker v29.4.0, Docker Compose v5.1.1).  
**Dự án:** `/Users/viethoang/Projects/smart-home-energy-system`  
**Tình trạng mã nguồn gốc (`/Users/viethoang/Projects/debs2014`):** Không bị sửa đổi, `house-0.csv` khớp từng byte (`cmp -s`).

---

## 1. Kết quả kiểm thử đơn vị (Unit Tests)

| Module | Bộ test | Kết quả | Nội dung kiểm thử |
|---|---|---|---|
| `common-lib` | `CommonLibTest` (5 test, JUnit 5) | **5/5 PASSED** | Quy ước key Redis (`house/...`, `plug/...`), `MedianUtils`, `ConvertUtils`, Thrift Binary round-trip (`TMeasurement`, `TPlugAvgMeasurement`, `THouseAvgMeasurement`), `AppConfig.buildJdbcUrl` |
| `sender` | `SenderModelTest` (2 test, chạy trong Maven build) | **2/2 PASSED** | Parse CSV `property=1` & `property=0`, tính `sleepMs` với `DEBS_SPEEDUP` (`1x`, `10x`, `0x`) |
| `aggregator` | `AggregationModelTest` (2 test, chạy trong Maven build) | **2/2 PASSED** | Tính `slice = floor(ts / 300)`, cộng dồn plug avg và tổng hợp house avg |
| `predictor` | `PredictionModelTest` (2 test, chạy trong Maven build) | **2/2 PASSED** | Fallback khi `median == null`, truy vấn 30 ngày `slice + 2 - i*288` và công thức `(avgLoad + median) / 2` |
| `predictor-mangal` | `MangalPredictionModelTest` (2 test, chạy trong Maven build) | **2/2 PASSED** | `adaptWeight` với `LAMBDA = 2.0`, giới hạn `[0, 1]`, chuyển đổi từ `INITIAL_WEIGHT = 0.5` |
| `anomaly-detection` | `AnomalyDetectionTest` (2 test, chạy trong Maven build) | **2/2 PASSED** | Hai heap `MedianContainer` (add/delete/findMedian), cửa sổ trượt `3600s` và sự kiện JSON thay đổi tỷ lệ |
| `arima-worker` | `tests/test_arima.py` (2 test, `pytest`) | **2/2 PASSED** | Dựng chuỗi thời gian (`max_slice = max - 1`, điền 0 cho gap), fit `pmdarima.ARIMA`, `model.update` và dự báo 3 bước `>= 0` |
| `management-ui` | `tests/test_portal.py` (2 test, `pytest`) | **2/2 PASSED** | Endpoint `/api/health`, bảo vệ auth `401` khi chưa đăng nhập, parser JSON log từ `anomaly-detection.log` |

---

## 2. Kết quả kiểm thử tích hợp & End-to-End (`verify_e2e.py` & `test_live_integration.py`)

### 2.1. Hạ tầng & Mạng Docker
- Toàn bộ 10 service luôn chạy (`mysql`, `redis`, `rabbitmq`, `grafana`, `management-ui`, `aggregator`, `predictor`, `predictor-mangal`, `arima-worker`, `anomaly-detection`) + `sender` (profile `sender`) chạy trên Docker bridge network riêng (`smarthome-energy-net`), **không dùng `network_mode: host`**.
- Healthcheck đều đạt `healthy`: `mysql:8.0`, `redis:7-alpine`, `rabbitmq:3-management`, `grafana/grafana:latest`, `management-ui`.

### 2.2. Kiểm tra 7 bảng MySQL (`smarthome_viethoang`) sau luồng stream thực tế (`DEBS_SPEEDUP=500.0`)
- `house`: **20 bản ghi** (liên tục từ `slice 4593288`).
- `plug`: **2,140 bản ghi**.
- `house_pred_debs2014`: **20 bản ghi**.
- `plug_pred_debs2014`: **2,140 bản ghi**.
- `house_pred_mangal`: **20 bản ghi**.
- `house_pred_arima`: **6 bản ghi** (ARIMA Worker tự huấn luyện khi `series_len >= 4`, dự báo 3 bước `max_slice + 1..3` và cập nhật ở chu kỳ 1 phút).
- `config`: **2 bản ghi** (`checkpoint = 16943977`, `arima_params` đầy đủ `house_id` 0..39).

### 2.3. Kiểm tra Redis (`redis:7-alpine`)
- `CONFIG GET appendonly` trả về **`yes`** (AOF persistence bật).
- Tổng số key sau stream thử nghiệm: **2,160 keys** (`house/*`: **20**, `plug/*`: **2,140**).
- Định dạng key khớp tuyệt đối regex `^house/window_size:\d+:house_id:\d+:slice:\d+$` và `^plug/window_size:\d+:house_id:\d+:household_id:\d+:plug_id:\d+:slice:\d+$`.

### 2.4. Kiểm tra RabbitMQ (`rabbitmq:3-management`)
- Đủ 5 fanout exchange (`measurement`, `plugAvgMeasurement`, `houseAvgMeasurement`, `housePrediction`, `plugPrediction`).
- Đủ 5 durable queue có consumer đang hoạt động (`measurement`, `measurementToCheckAnomaly`, `plugAvgMeasurement`, `houseAvgMeasurement`, `houseAvgMeasurementMangal`).

### 2.5. Đối chiếu tính toán với dữ liệu gốc (`data/house-0.csv` & `ducanh`)
Đối chiếu giá trị `avg_load` của `house_id = 0` trong database mới `smarthome_viethoang` với tổng trung bình tính trực tiếp từ `data/house-0.csv`:
- `slice 4593288`: DB mới `3369.1875` vs Ground truth CSV `3369.1876` (khớp trong sai số `float32` của MySQL).
- `slice 4593289`: DB mới `3373.5432` vs Ground truth CSV `3373.5432` (khớp chính xác).
- `slice 4593290`: DB mới `3371.2385` vs Ground truth CSV `3371.2385` (khớp chính xác).
- `slice 4593291`: DB mới `3363.8835` vs Ground truth CSV `3363.8836` (khớp chính xác với cả `ducanh.house` gốc `3363.8835`).
- *Ghi chú kỹ thuật*: Tại `slice 4593288..4593290`, database `ducanh` gốc trên máy có sai lệch nhẹ `0.02–0.4 W` so với Ground truth CSV do mã nguồn `AggregationModel.java` gốc không đồng bộ hóa thao tác read-modify-write trên `stateCache` giữa 32 thread. Phiên bản mới sử dụng `ConcurrentHashMap.compute` nguyên tử cho kết quả chính xác 100% theo công thức gốc.

### 2.6. Kiểm tra Anomaly Detection
- `logs/anomaly-detection.log` ghi nhận các sự kiện JSON hợp lệ theo cửa sổ trượt 3600s (`houseId`, `percentage`, `oldPercentage`, `cntPlugGreaterThanGlobal`, `cntPlugInHouse`, `ts_stop`).
- Portal đọc và hiển thị **20 sự kiện thực tế gần nhất** (không có cảnh báo giả).

### 2.7. Kiểm tra Grafana & Web Management Portal
- Grafana API (`/api/health`, `/api/datasources/uid/smarthome-mysql`, `/api/ds/query`, `/api/dashboards/uid/smarthome-energy-vi`) hoạt động với dữ liệu thật từ `smarthome_viethoang`.
- Web Management Portal (`http://localhost:8080`): Xác thực session HTTPOnly hoạt động, chặn truy cập chưa đăng nhập (`401`), hiển thị đủ trạng thái thực tế của 10 thành phần, thống kê 7 bảng MySQL, tra cứu Redis an toàn, kiểm tra tham số ARIMA `0..39` (chặn `house_id=99` với HTTP `400`), ghi nhật ký kiểm toán `management-audit.log` và không rò rỉ mật khẩu ra HTML.

### 2.8. Kiểm thử Persistence (`./stop.sh` -> `./start.sh`)
- Sau khi chạy `./stop.sh` (`docker compose --profile sender down`) và khởi động lại `./start.sh`:
  - Toàn bộ 7 bảng MySQL (`20` house, `2,140` plug, `20` DEBS, `20` Mangal, `6` ARIMA, `checkpoint=16943977`), `2,160` key Redis AOF, cấu hình Grafana và log đều được bảo toàn nguyên vẹn.
  - Phát hiện & đã khắc phục triệt để: khi RabbitMQ restart, các exchange không bền vững (`housePrediction`, `plugPrediction`) trước đó chưa được khai báo cho tới khi có message đầu tiên; đã cập nhật `MainApp` của `aggregator` và `predictor` để khai báo đầy đủ exchange ngay khi khởi động và kiểm chứng lại thành công qua chu kỳ restart.

---

## 3. Kiểm thử đa nền tảng (macOS ARM64 & Windows AMD64)

- **macOS Apple Silicon (`linux/arm64`)**: Đã build toàn bộ 7 Docker image, chạy unit test, integration test, E2E test và persistence test **thực tế trên MacBook Pro M1 Pro**.
- **Build đa kiến trúc `linux/amd64` (qua Docker Buildx trên macOS)**:
  - Đã build kiểm chứng thành công cho nền tảng `linux/amd64` đối với `sender/Dockerfile` (Java 17 Maven + JUnit), `arima-worker/Dockerfile` (`python:3.11-slim` + `pmdarima 2.0.4` + `numpy 1.26.4` + `statsmodels 0.14.6`) và `management-ui/Dockerfile`.
- **Line endings & Scripts Windows**:
  - Đã kiểm tra bằng lệnh `file`: toàn bộ `.sh`, `Dockerfile`, `.sql` dùng `LF`; toàn bộ `.ps1`, `.bat` dùng `CRLF` và cấu hình `.gitattributes`.
- **Phần chưa chạy thử trực tiếp trên máy Windows vật lý**:
  - Các script `start.ps1`, `start.bat`, `stop.ps1`, `stop.bat`, `status.ps1`, `status.bat`, `stream.ps1`, `stream.bat`, `migrate-db.ps1` chưa được thực thi trực tiếp trên hệ điều hành Windows 10/11 thực tế trong phiên làm việc này (do môi trường hiện tại là macOS).
  - `migrate-db.sh` chưa chạy ghi vào `smarthome_viethoang` từ `ducanh` trong lần chạy nghiệm thu cuối cùng để giữ nguyên dữ liệu streaming mới khởi tạo từ `house-0.csv` (có thể chạy bất kỳ lúc nào sau khi cấu hình `OLD_DB_PASSWORD` trong `.env`).
