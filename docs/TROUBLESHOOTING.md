# Xử Lý Sự Cố Thường Gặp (`TROUBLESHOOTING.md`)

## 1. Xung đột cổng (Port already allocated)
- **Nguyên nhân**: Hệ thống gốc `debs2014` hoặc một dịch vụ khác đang chiếm cổng `3306`, `6666`, `5672`, `15672`, `3002` hoặc `8080`.
- **Cách xử lý**: Đổi các biến cổng ngoài trong `.env` (`DB_EXTERNAL_PORT`, `REDIS_EXTERNAL_PORT`, `RABBITMQ_EXTERNAL_PORT`, `RABBITMQ_MANAGEMENT_PORT`, `GRAFANA_PORT`, `MANAGEMENT_PORT`) mà không cần sửa cổng nội bộ Docker.

## 2. Bảng `house_pred_arima` chưa có dữ liệu mới ngay lập tức
- **Nguyên nhân đúng theo nghiệp vụ**:
  1. Aggregator ghi batch vào bảng `house` mỗi **15 giây**.
  2. ARIMA Worker bỏ qua slice cuối cùng chưa hoàn tất (`max_slice = max(slice) - 1`) và yêu cầu **tối thiểu 4 điểm dữ liệu hoàn chỉnh** (`len(data) >= 4`).
  3. Chu kỳ cập nhật của ARIMA Worker là mỗi **1 phút** (`run_forecast`).
- **Cách xử lý**: Tiếp tục stream qua ít nhất 5 slice (25 phút dữ liệu mô phỏng, khoảng 15 giây thực tế ở tốc độ `100x`) và chờ tối đa 1 phút để ARIMA Worker chạy chu kỳ tiếp theo.

## 3. Trọng số `weight` trong `house_pred_mangal` có giá trị `NULL`
- **Nguyên nhân đúng theo thuật toán**: Mangal WA+ và DEBS 2014 WA truy vấn lịch sử **30 ngày trước** cùng khung giờ trong Redis (`slice + 2 - i * 288`, `i = 1..30`). Nếu chạy từ Redis trống với `house-0.csv` (dữ liệu ~16.7 giờ đầu), chưa có dữ liệu ngày hôm trước nên `historyMedian == null` -> dự báo trả về `avgLoad` và `weight = NULL`.

## 4. Thay đổi `DEBS_SPEEDUP` nhưng tốc độ stream chưa đổi
- **Nguyên nhân**: `sender` chỉ đọc `DEBS_SPEEDUP` khi tiến trình khởi động (`processFile()`).
- **Cách xử lý**: Khởi động lại `sender` từ Web Management Portal hoặc dừng `Ctrl+C` và chạy lại `./stream.sh <speedup>`.

## 5. Không thể reset `checkpoint` trên Management Portal
- **Nguyên nhân**: Cơ chế bảo vệ chống xung đột đọc/ghi đồng thời ngăn không cho reset khi `sender` đang chạy.
- **Cách xử lý**: Dừng `sender` trước khi nhấn nút **Reset Checkpoint về 0**.

## 6. Lỗi `exec format error` hoặc lỗi line ending trên shell script
- **Cách xử lý**: Kiểm tra `.gitattributes` và chuyển các tệp `.sh` về `LF` (`sed -i 's/\r$//' *.sh`).
