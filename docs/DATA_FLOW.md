# Luồng Dữ Liệu Hệ Thống (`DATA_FLOW.md`)

## 1. Dữ liệu đầu vào (`data/house-0.csv`)
- Bản sao nguyên bản 100% từ `/Users/viethoang/Projects/debs2014/house-0.csv` (5,491,244 dòng, ~176 MB).
- Định dạng 7 cột CSV: `id,timestamp,value,property,plug_id,household_id,house_id`.
- Quy tắc lọc:
  - `property == 1`: tải tức thời (Watt), được đóng gói thành `TMeasurement` và phát lên RabbitMQ.
  - `property == 0`: bỏ qua (không gửi message), nhưng dòng đầu tiên của tệp vẫn thiết lập mốc `timestampDelta = nowMs - timestamp * 1000` đúng như mã nguồn gốc.

---

## 2. Chi tiết từng bước trong Pipeline

### Bước 1: Sender (`sender`)
1. Đọc `checkpoint` (byte offset trong tệp CSV) từ bảng `config` (`id = 'checkpoint'`).
2. Mở `house-0.csv` bằng `RandomAccessFile`, `seek(checkpoint)`.
3. Đọc từng dòng:
   - Ghi nhận `fp = file.getFilePointer()` ngay sau khi đọc dòng.
   - Tính `sleepMs = max(0, ts * 1000 - (nowMs - timestampDelta))`, chia cho `DEBS_SPEEDUP` nếu `DEBS_SPEEDUP > 0` (ngược lại `0`).
   - Lập lịch gửi `TMeasurement` lên exchange `measurement` (type `fanout`, routingKey `""`, Thrift `TBinaryProtocol`).
   - Khi gửi thành công, cập nhật `checkpoint` trong bộ nhớ (`AtomicLong`) và định kỳ **1 giây/lần** ghi `UPDATE config SET value = ? WHERE id = 'checkpoint'`.

### Bước 2: Aggregator (`aggregator`)
1. Lắng nghe queue `measurement` (durable, bound vào exchange `measurement`).
2. Với mỗi `TMeasurement`:
   - `window_size = 5` (phút), `slice = floor(timestamp / 300)`, `startTime = slice * 300`.
   - Cập nhật trạng thái ổ cắm `(houseId, householdId, plugId, slice)`: `sumLoad += value`, `count += 1`, `avgLoad = sumLoad / count`.
   - Phát `TPlugAvgMeasurement` lên exchange `plugAvgMeasurement` (fanout).
   - Cộng `avgLoad` của toàn bộ ổ cắm đã ghi nhận trong cùng `houseId` tại cùng `slice` để tạo `THouseAvgMeasurement` và phát lên exchange `houseAvgMeasurement` (fanout).
   - Đưa `TPlugAvgMeasurement` và `THouseAvgMeasurement` vào buffer ghi batch.
3. Mỗi **15 giây**, `SaveWorker` xả buffer:
   - Ghi Redis:
     - `SET house/window_size:5:house_id:<houseId>:slice:<slice> "<avgLoad>"`
     - `SET plug/window_size:5:house_id:<houseId>:household_id:<householdId>:plug_id:<plugId>:slice:<slice> "<avgLoad>"`
   - Upsert MySQL vào bảng `house` và `plug` (`ON DUPLICATE KEY UPDATE`).

### Bước 3: Predictor DEBS 2014 WA (`predictor`)
1. Lắng nghe `houseAvgMeasurement` (queue `houseAvgMeasurement`) và `plugAvgMeasurement` (queue `plugAvgMeasurement`).
2. Với mục tiêu dự báo `targetSlice = slice + 2`:
   - Tính `numSlicesPerDay = ceil(1440 / windowSize)` (= `288`).
   - Truy vấn `MGET` từ Redis cho 30 key lịch sử: `targetSlice - i * 288` với `i = 1..30`.
   - Lọc giá trị tồn tại, tính `median`.
   - Nếu `median == null`: `prediction = avgLoad`.
   - Ngược lại: `prediction = (avgLoad + median) / 2.0`.
3. Phát kết quả lên `housePrediction` / `plugPrediction` (fanout) và đưa vào buffer **15 giây** lưu vào `house_pred_debs2014` / `plug_pred_debs2014`.

### Bước 4: Predictor Mangal WA+ (`predictor-mangal`)
1. Lắng nghe queue `houseAvgMeasurementMangal` (durable, bound vào exchange `houseAvgMeasurement`).
2. Truy vấn `MGET` 30 ngày tương tự để tính `historyMedian`.
3. Nếu `historyMedian == null`: `prediction = avgLoad`, `weight = null`.
4. Nếu `historyMedian != null`:
   - Tìm trạng thái trước đó tại `slice - 2` trong `weightMap`.
   - Nếu có: `weight = clamp((oldWeight * 2.0 - (avgLoad - oldAvg) * (oldMedian - oldAvg)) / (2.0 + (oldMedian - oldAvg)^2), 0, 1)`.
   - Nếu chưa có: `weight = 0.5`.
   - Lưu `(avgLoad, historyMedian, weight)` tại `slice` vào `weightMap`.
   - `prediction = weight * historyMedian + (1 - weight) * avgLoad`.
5. Lưu vào buffer **15 giây** và upsert vào `house_pred_mangal` (kèm cột `weight`).

### Bước 5: ARIMA Worker (`arima-worker`)
1. Khởi chạy ngay lúc boot, lặp mỗi **1 phút** (`run_forecast`) và **15 phút** (`retrain_all_models`), dùng `ProcessPoolExecutor(max_workers=4)` cho `house_id` từ `0` đến `39`.
2. Đọc tham số từ `config` (`id = 'arima_params'`), đọc dữ liệu từ `house` (`window_size = 5`), bỏ qua slice cao nhất chưa hoàn tất (`max_slice = max(slice) - 1`), điền `0` cho slice thiếu.
3. Nếu `len(data) >= 4`, fit `pmdarima.ARIMA(order=arima_params)`. Các lần chạy sau dùng `model.update()` cho các slice hoàn tất mới (`last_trained_slice + 1 .. new_max_slice`).
4. Dự báo 3 bước `max_slice + 1..3`, chặn dưới `max(pred, 0)` và `merge` vào bảng `house_pred_arima`.

### Bước 6: Anomaly Detection (`anomaly-detection`)
1. Lắng nghe queue `measurementToCheckAnomaly` (durable, bound vào exchange `measurement`).
2. Duy trì hàng đợi trượt `3600` giây cho từng ổ cắm; các bản ghi cũ hơn `measurement.timestamp - 3600` bị loại bỏ khỏi `plugMedianContainer` và `globalMedianContainer` (hai heap `TreeMultiset`).
3. Thêm giá trị mới vào cả hai `MedianContainer`, tính `plugMedian` và `globalMedian`.
4. Tính `percentage = (cntPlugGreaterThanGlobal / cntPlugInHouse) * 100`.
5. Nếu `percentage` thay đổi so với `oldPercentage` của `houseId`, ghi JSON log vào stdout và `logs/anomaly-detection.log`.
