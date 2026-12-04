# Phân Tích Hệ Thống Gốc (`debs2014`)

Tài liệu này ghi nhận toàn bộ kết quả phân tích mã nguồn, cấu trúc dữ liệu, giao thức truyền thông, thuật toán và hạ tầng của hệ thống gốc tại `/Users/viethoang/Projects/debs2014` trước khi thiết kế và xây dựng dự án mới `/Users/viethoang/Projects/smart-home-energy-system`.

---

## 1. Kiến trúc tổng thể

Hệ thống gốc mô phỏng và xử lý luồng dữ liệu đo lường năng lượng Smart Home theo bài toán **ACM DEBS 2014 Grand Challenge** theo kiến trúc hướng sự kiện (Event-Driven / Microservices):

1. **Tầng phát dữ liệu (`debs2014-sender-main`)**: Đọc tập tin CSV lịch sử (`house-0.csv`), lọc các bản ghi công suất tức thời (`property == 1`), mô phỏng phát theo thời gian thực có hệ số tăng tốc (`DEBS_SPEEDUP`), tuần tự hóa bằng **Apache Thrift Binary Protocol** (`TMeasurement`) và đẩy lên RabbitMQ exchange `measurement`.
2. **Tầng tổng hợp (`debs2014-aggregator-main`)**: Nhận `TMeasurement` từ queue `measurement`, gom nhóm theo cửa sổ thời gian cố định **5 phút** (`slice = floor(timestamp / 300)`), tính tải trung bình cho từng ổ cắm (`TPlugAvgMeasurement`) và tổng tải trung bình toàn ngôi nhà (`THouseAvgMeasurement`). Phát ra 2 exchange tương ứng (`plugAvgMeasurement`, `houseAvgMeasurement`), đồng thời định kỳ mỗi **15 giây** lưu batch vào MySQL (`house`, `plug`) và Redis Cache.
3. **Tầng dự báo (3 mô hình song song)**:
   - **DEBS 2014 Weighted Average (`debs2014-predictor-main`)**: Nghe `houseAvgMeasurement` và `plugAvgMeasurement`, truy vấn lịch sử 30 ngày cùng khung giờ từ Redis (`MGET`), tính `median`, dự báo `slice + 2`, phát ra `housePrediction` / `plugPrediction` và lưu vào MySQL (`house_pred_debs2014`, `plug_pred_debs2014`) mỗi 15 giây.
   - **Mangal Adaptive WA+ (`debs2014-predictor-mangal-main`)**: Nghe queue riêng `houseAvgMeasurementMangal` gắn vào exchange `houseAvgMeasurement`, truy vấn lịch sử 30 ngày từ Redis, tự thích nghi trọng số `weight` (`INITIAL_WEIGHT = 0.5`, `LAMBDA = 2.0`, giới hạn `[0, 1]`), dự báo `slice + 2` và lưu vào `house_pred_mangal` mỗi 15 giây.
   - **ARIMA Worker (`debs2014-arima-worker-master`)**: Dịch vụ Python (`pmdarima` + `SQLAlchemy` + `APScheduler` + `ProcessPoolExecutor`) đọc dữ liệu đã tổng hợp từ bảng `house` và tham số `arima_params` từ `config` cho `house_id` 0..39. Huấn luyện khi đủ >= 4 điểm dữ liệu hoàn chỉnh, cập nhật tăng dần (`model.update`) mỗi **1 phút**, retrain toàn bộ mỗi **15 phút**, dự báo 3 bước (`max_slice + 1..3`) và lưu vào `house_pred_arima`.
4. **Tầng phát hiện bất thường (`debs2014-anomaly-detection-main`)**: Nghe queue `measurementToCheckAnomaly` gắn vào exchange `measurement`, duy trì cửa sổ trượt **1 giờ** (`3600` giây) bằng cấu trúc hai heap `MedianContainer` (`TreeMultiset`), tính median từng ổ cắm và median toàn cục (`globalMedian`), tính tỷ lệ phần trăm ổ cắm trong nhà có `plugMedian > globalMedian`, và ghi log JSON mỗi khi tỷ lệ thay đổi.
5. **Tầng hạ tầng và trực quan hóa**:
   - **MySQL 8.0**: Lưu dữ liệu thực tế, dự đoán và cấu hình trong database `ducanh` (7 bảng).
   - **Redis 7 Alpine**: Lưu giá trị trung bình của từng `slice` với độ bền AOF (`--appendonly yes`).
   - **RabbitMQ 3 Management**: Trung gian truyền thông điệp Thrift binary qua fanout exchange.
   - **Grafana**: Trực quan hóa dữ liệu từ MySQL.

---

## 2. Vai trò từng module và công nghệ sử dụng

| Module gốc | Ngôn ngữ / Framework | Công nghệ chính | Vai trò |
|---|---|---|---|
| `debs2014-common-lib-main` | Java 8 (Maven) | Apache Thrift 0.20.0, RabbitMQ AMQP 5.21.0, MySQL Connector 8.0.28, Jedis 5.1.0, Guava 32.1.2, Log4j 1.2.17 | Thư viện dùng chung: Thrift structs (`TMeasurement`, `TPlugAvgMeasurement`, `THouseAvgMeasurement`), `RabbitMQNotifier`, `RabbitMQWatcher`, `SqlDao`, `ZConfig`, `ZLogger`, `SchedulerTask`, `ThreadPoolWrapper`, `GCacheWrapper`, `ConvertUtils`, `CommonUtils` |
| `debs2014-sender-main` | Java 8 (Maven Shade) | `RandomAccessFile`, `ScheduledExecutorService(32)`, `Semaphore(1000000)` | Đọc `house-0.csv`, khôi phục/cập nhật `checkpoint` (1s/lần), phát `TMeasurement` theo `DEBS_SPEEDUP` |
| `debs2014-aggregator-main` | Java 8 (Maven Shade) | `GCacheWrapper`, `ConcurrentHashMap`, Jedis, `SqlDao` | Tổng hợp cửa sổ 5 phút cho `plug` và `house`, phát RabbitMQ, lưu batch 15s vào MySQL & Redis |
| `debs2014-predictor-main` | Java 8 (Maven Shade) | Jedis (`MGET`), `SqlDao`, `RabbitMQNotifier/Watcher` | Dự báo DEBS 2014 WA (`slice + 2`) cho cả `house` và `plug`, phát `housePrediction` / `plugPrediction` và lưu MySQL |
| `debs2014-predictor-mangal-main` | Java 8 (Maven Shade) | Jedis (`MGET`), `GCacheWrapper` (`weightMap`), `SqlDao` | Dự báo Mangal Adaptive WA+ (`slice + 2`) cho `house`, thích nghi `weight` và lưu `house_pred_mangal` |
| `debs2014-arima-worker-master` | Python 3.9 | `pmdarima==2.0.4`, `numpy==1.26.4`, `SQLAlchemy==2.0.35`, `PyMySQL==1.1.1`, `APScheduler==3.10.4` | Huấn luyện & dự báo 3 bước ARIMA cho `house_id` 0..39, cập nhật mỗi 1 phút, retrain mỗi 15 phút |
| `debs2014-anomaly-detection-main` | Java 8 (Maven Shade) | Guava `TreeMultiset` (`MedianContainer`), Gson 2.10.1, OkHttp 4.12.0 (commented Telegram) | Phát hiện bất thường cửa sổ trượt 3600s, ghi log JSON khi tỷ lệ thay đổi |
| `debs2014-research-main` | Python | gRPC/Protobuf, MessagePack, JSON | Module benchmark tuần tự hóa độc lập (không chạy trong luồng streaming chính) |

---

## 3. Luồng dữ liệu chi tiết từ đầu vào đến đầu ra

```
[house-0.csv] (5,491,244 dòng; 2,745,622 dòng property=1)
       │
       ▼ (Sender đọc theo checkpoint, tốc độ DEBS_SPEEDUP)
[RabbitMQ Exchange: measurement (fanout)]
       ├──────────────────────────────────────────┐
       ▼ (Queue: measurement)                     ▼ (Queue: measurementToCheckAnomaly)
[Aggregator]                               [Anomaly Detection]
  ├─ Cửa sổ 5 phút: slice = floor(ts/300)    ├─ Cửa sổ trượt 3600s (LinkedList + 2-heap MedianContainer)
  ├─ Batch 15s -> Redis + MySQL (house, plug) └─ Log JSON qua ZLogger khi tỷ lệ nhà thay đổi
  │
  ├──▶ [Exchange: plugAvgMeasurement] ──▶ (Queue: plugAvgMeasurement) ──▶ [Predictor DEBS 2014]
  │                                                                          ├─ MGET 30 ngày Redis
  │                                                                          ├─ Exchange: plugPrediction
  │                                                                          └─ Batch 15s -> MySQL (plug_pred_debs2014)
  └──▶ [Exchange: houseAvgMeasurement]
         ├──▶ (Queue: houseAvgMeasurement) ────────▶ [Predictor DEBS 2014]
         │                                             ├─ MGET 30 ngày Redis
         │                                             ├─ Exchange: housePrediction
         │                                             └─ Batch 15s -> MySQL (house_pred_debs2014)
         └──▶ (Queue: houseAvgMeasurementMangal) ──▶ [Predictor Mangal]
                                                       ├─ MGET 30 ngày Redis + weightMap
                                                       └─ Batch 15s -> MySQL (house_pred_mangal)

[MySQL: house + config] ──▶ [ARIMA Worker (1 phút update / 15 phút retrain)] ──▶ [MySQL: house_pred_arima]
[MySQL (7 bảng)] ──▶ [Grafana Dashboard]
```

---

## 4. Kết nối chi tiết với MySQL, Redis và RabbitMQ

### 4.1. MySQL (`init.sql` - 7 bảng)
- `house`: PK `(window_size, house_id, start_time)`, index `idx_house_slice (house_id, window_size, slice)`. Lưu `avg_load`, `updated_at`.
- `plug`: PK `(window_size, house_id, household_id, plug_id, start_time)`. Lưu `slice`, `avg_load`, `updated_at`.
- `house_pred_debs2014`: PK `(window_size, house_id, start_time)`, index `idx_pred_debs_slice (house_id, window_size, slice)`.
- `plug_pred_debs2014`: PK `(window_size, house_id, household_id, plug_id, start_time)`.
- `house_pred_mangal`: PK `(window_size, house_id, start_time)`, index `idx_pred_mangal_slice (house_id, window_size, slice)`, có thêm cột `weight FLOAT`.
- `house_pred_arima`: PK `(window_size, house_id, start_time)`, index `idx_pred_arima_slice (house_id, window_size, slice)`.
- `config`: PK `id VARCHAR(100)`, `value LONGTEXT`. Seed: `checkpoint = '0'` và `arima_params` cho `house_id` `"0"` đến `"39"` với `[1, 0, 1]`.

Các thành phần truy cập MySQL:
- **Sender**: Đọc và cập nhật `config` (`id='checkpoint'`) mỗi 1 giây.
- **Aggregator**: Upsert `house` và `plug` mỗi 15 giây (`ON DUPLICATE KEY UPDATE`).
- **Predictor DEBS 2014**: Upsert `house_pred_debs2014` và `plug_pred_debs2014` mỗi 15 giây.
- **Predictor Mangal**: Upsert `house_pred_mangal` (kèm `weight`) mỗi 15 giây.
- **ARIMA Worker**: Đọc `config` (`arima_params`) và `house` (`window_size=5`), `merge` vào `house_pred_arima`.
- **Grafana**: Truy vấn `house`, `plug`, `house_pred_debs2014`, `house_pred_mangal`, `house_pred_arima`.

### 4.2. Redis
- Kiểu dữ liệu: **String** (`jedis.set` / `jedis.mget`), không đặt TTL.
- Cấu trúc key:
  - House: `house/window_size:<windowSize>:house_id:<houseId>:slice:<slice>`
  - Plug: `plug/window_size:<windowSize>:house_id:<houseId>:household_id:<householdId>:plug_id:<plugId>:slice:<slice>`
- Giá trị: Chuỗi thập phân của `double avgLoad` (`Double.toString(avgLoad)`).
- Thành phần ghi: **Aggregator** (trong `SaveWorker` chạy mỗi 15 giây).
- Thành phần đọc: **Predictor DEBS 2014** (`MGET` 30 ngày cho cả house và plug) và **Predictor Mangal** (`MGET` 30 ngày cho house).

### 4.3. RabbitMQ
- Kiểu serialization: **Apache Thrift `TBinaryProtocol`**.
- Exchange type: **`fanout`** (`durable=false`, `autoDelete=false` theo mặc định `channel.exchangeDeclare(name, "fanout")`).
- Queues: Tất cả queue khai báo `durable=true, exclusive=false, autoDelete=false`, bind với `routingKey=""`, consume với `autoAck=true`:
  - Exchange `measurement` -> Queue `measurement` (Aggregator), Queue `measurementToCheckAnomaly` (Anomaly Detection).
  - Exchange `plugAvgMeasurement` -> Queue `plugAvgMeasurement` (Predictor DEBS 2014).
  - Exchange `houseAvgMeasurement` -> Queue `houseAvgMeasurement` (Predictor DEBS 2014), Queue `houseAvgMeasurementMangal` (Predictor Mangal).
  - Exchange `housePrediction` (Predictor DEBS 2014 publish).
  - Exchange `plugPrediction` (Predictor DEBS 2014 publish).

---

## 5. Thuật toán dự đoán và phát hiện bất thường

1. **Tổng hợp (Aggregator)**:
   - `window_size = 5` phút.
   - `slice = floor(timestamp / 300)`, `startTime = slice * 300`.
   - Với mỗi `TMeasurement` đến, cập nhật `sumLoad += value`, `count += 1`, `avgLoad = sumLoad / count` cho ổ cắm trong `slice` đó, rồi cộng `avgLoad` của tất cả ổ cắm đã biết thuộc cùng `houseId` trong cùng `slice` để ra `houseAvgLoad`.
2. **DEBS 2014 WA (`debs2014-predictor-main`)**:
   - `numSlicesPerDay = ceil(1440 / windowSize) = 288`.
   - Truy vấn 30 ngày trước cho mục tiêu `targetSlice = slice + 2`: các key tại `slice + 2 - i * numSlicesPerDay` (`i = 1..30`).
   - Lọc giá trị khác `null`, tính `median` (nếu lẻ lấy phần tử giữa, nếu chẵn lấy trung bình 2 phần tử giữa).
   - Nếu `median == null`: `prediction = avgLoad`. Ngược lại: `prediction = (avgLoad + median) / 2`.
   - Lưu tại `slice + 2`, `startTime = (slice + 2) * windowSize * 60`.
3. **Mangal Adaptive WA+ (`debs2014-predictor-mangal-main`)**:
   - `INITIAL_WEIGHT = 0.5`, `LAMBDA = 2.0`, giới hạn `0 <= weight <= 1`.
   - Truy vấn 30 ngày tương tự để tính `historyMedian`.
   - Nếu `historyMedian == null`: `prediction = avgLoad`, `weight = null`.
   - Nếu có `historyMedian`: tra cứu `weightMap` tại `slice - 2`. Nếu có dữ liệu `(currentAvg, historyMedian, weight)` từ `slice - 2`, cập nhật:
     `weight = clamp((oldWeight * LAMBDA - (actualLoad - currentAvg) * (oldHistoryMedian - currentAvg)) / (LAMBDA + (oldHistoryMedian - currentAvg)^2), 0, 1)`.
     Ngược lại dùng `INITIAL_WEIGHT = 0.5`.
   - Lưu `(avgLoad, historyMedian, weight)` vào `weightMap` tại `slice`.
   - `prediction = weight * historyMedian + (1 - weight) * avgLoad`.
4. **ARIMA Worker (`debs2014-arima-worker-master`)**:
   - Với từng `house_id` 0..39, lấy chuỗi dữ liệu `house` (`window_size=5`) từ `min_slice` đến `max_slice = max(slice) - 1` (loại bỏ slice cuối cùng chưa hoàn tất), điền `0` cho slice bị thiếu.
   - Yêu cầu tối thiểu `len(data) >= 4`.
   - Fit `pmdarima.ARIMA(order=arima_params)`.
   - Mỗi 1 phút kiểm tra slice hoàn tất mới (`slice > last_trained_slice` và `<= new_max_slice`), cập nhật bằng `model.update()`.
   - Mỗi 15 phút retrain lại toàn bộ từ đầu bằng `build_initial_model`.
   - Dự báo 3 bước `max_slice + 1..3`, chặn dưới `max(predicted_load, 0)`, lưu `house_pred_arima`.
5. **Anomaly Detection (`debs2014-anomaly-detection-main`)**:
   - Cửa sổ trượt 1 giờ (`measurement.timestamp - oldest.timestamp > 3600` thì loại bỏ khỏi đầu hàng đợi và xóa khỏi `plugMedianContainer` và `globalMedianContainer`).
   - `MedianContainer` dùng 2 `TreeMultiset`: `lowerHalf` (giảm dần) và `upperHalf` (tăng dần), luôn giữ `upperHalf.size() <= lowerHalf.size() <= upperHalf.size() + 1`.
   - Tính `cntPlugGreaterThanGlobal` (số ổ cắm trong nhà có `plugMedian > globalMedian`), `percentage = cntPlugGreaterThanGlobal / cntPlugInHouse * 100`.
   - Khi `percentage` thay đổi so với `oldPercentage` của nhà đó, ghi log JSON qua `ZLogger`.

---

## 6. Bảng đối chiếu chức năng đầy đủ

| # | Tên chức năng | Module | Đầu vào | Quy trình xử lý | Message (gửi/nhận) | DB truy cập | Redis key | Đầu ra | Điều kiện hoạt động | Cách kiểm thử |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | Đọc & phát stream CSV theo checkpoint | Sender | `house-0.csv`, `config.checkpoint`, `DEBS_SPEEDUP` | Seek tới `checkpoint`, lọc `property==1`, tính `sleepMs`, lập lịch gửi, cập nhật `checkpoint` mỗi 1s | Gửi `TMeasurement` lên exchange `measurement` | Đọc/ghi `config` (`checkpoint`) | Không | Stream sự kiện `TMeasurement` | File CSV tồn tại, MySQL & RabbitMQ sẵn sàng | Unit test parse/filter/speedup + Integration test RabbitMQ & checkpoint |
| 2 | Tổng hợp cửa sổ 5 phút | Aggregator | `TMeasurement` | `slice=floor(ts/300)`, cộng dồn plug avg, tổng hợp house avg, buffer 15s | Nhận queue `measurement`; gửi `plugAvgMeasurement` & `houseAvgMeasurement` | Upsert `house`, `plug` | Ghi `house/...` và `plug/...` | Giá trị trung bình 5 phút trong DB/Redis/RabbitMQ | RabbitMQ, Redis, MySQL sẵn sàng | Unit test slice/avg + Integration test Redis/MySQL |
| 3 | Dự báo DEBS 2014 WA | Predictor | `THouseAvgMeasurement`, `TPlugAvgMeasurement` | `MGET` 30 ngày tại `slice+2-i*288`, tính median, `(avg+median)/2`, buffer 15s | Nhận `houseAvgMeasurement`, `plugAvgMeasurement`; gửi `housePrediction`, `plugPrediction` | Upsert `house_pred_debs2014`, `plug_pred_debs2014` | Đọc `house/...`, `plug/...` | Dự báo `slice + 2` | RabbitMQ, Redis, MySQL sẵn sàng | Unit test median & công thức + Test với fixture 30 ngày Redis |
| 4 | Dự báo Mangal WA+ | Predictor Mangal | `THouseAvgMeasurement` | `MGET` 30 ngày, tra `weightMap[slice-2]`, cập nhật `weight` theo `LAMBDA=2.0`, tính weighted avg | Nhận queue `houseAvgMeasurementMangal` (bind `houseAvgMeasurement`) | Upsert `house_pred_mangal` | Đọc `house/...` | Dự báo `slice + 2` kèm `weight` | RabbitMQ, Redis, MySQL sẵn sàng | Unit test `adaptWeight` & clamp `[0,1]` + Integration test |
| 5 | Dự báo ARIMA 3 bước | ARIMA Worker | Bảng `house`, `config.arima_params` | Fit `ARIMA(order)` khi `len>=4`, `model.update` 1p, retrain 15p, `predict(3)` | Không | Đọc `house`, `config`; merge `house_pred_arima` | Không | Dự báo `max_slice+1..3` | `house` có >=4 slice hoàn tất (`max_slice = max-1`) | Unit test `build_initial_model`, `predict(3)`, clamp `>=0` |
| 6 | Phát hiện bất thường | Anomaly Detection | `TMeasurement` | Sliding window 3600s, 2-heap `MedianContainer`, đếm plug > globalMedian, tính `%` | Nhận queue `measurementToCheckAnomaly` (bind `measurement`) | Không | Không | Log JSON sự kiện khi `%` thay đổi | RabbitMQ sẵn sàng | Unit test `MedianContainer` & sliding window 3600s |
| 7 | Trực quan hóa Grafana | Grafana | Bảng `house`, `plug`, `house_pred_*` | Provision datasource & dashboard SQL | Không | Đọc MySQL | Không | Biểu đồ & bảng chỉ số | MySQL sẵn sàng & có dữ liệu | Kiểm tra provisioning & kết quả query thực tế |

---

## 7. Các hạn chế của hệ thống gốc & đối chiếu với Prompt

### 7.1. Hạn chế kỹ thuật của hệ thống gốc
1. **Phụ thuộc `network_mode: host` và hardcode IP/Credentials**: 4 service Java trong `docker-compose.yml` dùng `network_mode: host`, hardcode `127.0.0.1`, `ducanh`, `123456a@` trong `conf/*.config.ini`, không chạy được trong bridge network cô lập hoặc đa nền tảng sạch sẽ.
2. **Phụ thuộc `.jar` biên dịch sẵn và `.m2` cục bộ**: Không có multi-stage `Dockerfile` cho Java services; phải mount cả thư mục nguồn vào container `maven:3.8-eclipse-temurin-8` và chạy JAR có sẵn.
3. **Không có cơ chế retry kết nối lúc khởi động**: Nếu RabbitMQ/MySQL/Redis khởi động chậm hơn worker, worker văng `RuntimeException` và phải phụ thuộc `restart: unless-stopped`.
4. **Concurrency bug tiềm ẩn trong `AggregationModel`**: Read-modify-write trên `stateCache` giữa 32 thread không được đồng bộ hóa theo khóa `TStateKey`, có thể mất cập nhật khi tải cao.
5. **Anomaly Detection chỉ xuất ra stdout**: Không có tập tin log bền vững để Management Portal truy vấn lịch sử bất thường.
6. **Grafana UID mismatch & ngôn ngữ tiếng Anh**: `debs2014.json` tham chiếu UID cứng `P90B89218CF9BEBEF` không được định nghĩa trong `mysql.yml`; toàn bộ giao diện bằng tiếng Anh và thiếu Web Management Portal.
7. **Không có script vận hành cho Windows** (`.bat`, `.ps1`) và không có script migration database an toàn.

### 7.2. Đối chiếu các điểm khác biệt giữa Prompt và Mã nguồn gốc (Đã xác minh)
1. **Cổng Redis nội bộ**:
   - *Mã nguồn gốc*: `docker-compose.yml` chạy `redis-server --port 6666 --appendonly yes` (cả nội bộ và bên ngoài đều `6666`).
   - *Yêu cầu Prompt (Mục 8 & 10.3)*: Cổng nội bộ Docker `6379`, cổng bên ngoài mặc định `6666`. Hệ thống mới sẽ cấu hình `redis` nghe cổng nội bộ `6379` với `--appendonly yes` và ánh xạ `${REDIS_EXTERNAL_PORT:-6666}:6379`, đồng thời mọi service đọc từ biến `REDIS_HOST` / `REDIS_PORT`.
2. **Lọc `property == 1` và tính `timestampDelta` trong `SenderModel`**:
   - *Mã nguồn gốc*: `firstMeasurement` đặt `timestampDelta = System.currentTimeMillis() - timestamp * 1000L` ở dòng đầu tiên đọc được trước khi kiểm tra `if (!measurement.property) continue;`. Hệ thống mới bảo toàn đúng thứ tự này.
3. **Nơi lưu sự kiện bất thường (`Anomaly Detection`)**:
   - *Mã nguồn gốc*: Chỉ ghi JSON ra `LOG.info(log)` (console stdout), không ghi vào MySQL hay Redis (Telegram đã bị comment).
   - *Giải pháp tuân thủ*: Giữ nguyên 7 bảng MySQL, không tạo bảng mới; cấu hình `anomaly-detection` ghi log JSON ra cả stdout và tệp `./logs/anomaly-detection.log` để Management Portal đọc trực tiếp theo đúng Mục 6.6 và 12.6.
4. **Công thức tính MAE trên Grafana**:
   - *Mã nguồn gốc (`debs2014.json`)*: Tính bằng SQL `ROUND(AVG(ABS(h.avg_load - p.avg_load)), 2)` khi join `house` với `house_pred_debs2014` và `house_pred_mangal` trên `(house_id, window_size, start_time)`. Hệ thống mới giữ nguyên công thức này cho cả DEBS 2014, Mangal và áp dụng đồng nhất cho ARIMA khi so sánh.
5. **Dữ liệu `house-0.csv` (< 24 giờ)**:
   - *Thực tế dữ liệu*: `house-0.csv` có 5,491,244 dòng từ `ts=1377986401` (2013-08-31 22:00:01 UTC) đến `ts=1378046639` (2013-09-01 14:43:59 UTC), tức ~16.7 giờ. Do đó nếu chạy từ Redis trống, `slice + 2 - i * 288` (`i=1..30`) chưa có key lịch sử ngày trước nên `median == null`, dẫn đến DEBS 2014 WA trả về `avgLoad` và Mangal trả về `avgLoad` với `weight = NULL` (đây là hành vi chính xác của mã nguồn gốc). Khi có dữ liệu lịch sử 1..30 ngày trong Redis, công thức median và adaptive weight sẽ kích hoạt đầy đủ.
