# Thiết Kế Cơ Sở Dữ Liệu & Migration (`DATABASE.md`)

## 1. Thông tin cơ sở dữ liệu mới
- **Hệ quản trị**: `mysql:8.0` (với `--default-authentication-plugin=mysql_native_password` hoặc `caching_sha2_password` tương thích `mysql-connector-java 8.0.28` & `PyMySQL 1.1.1`).
- **Tên database mặc định**: `smarthome_viethoang` (hoàn toàn độc lập với database gốc `ducanh`).
- **Cấu hình kết nối**: Lấy qua biến môi trường `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` (không hardcode thông tin đăng nhập).

---

## 2. Bảo toàn Schema 7 bảng

`database/init.sql` giữ nguyên 100% tên bảng, tên cột, kiểu dữ liệu, Primary Key, Index, `ENGINE=InnoDB` và `utf8mb4_unicode_ci` từ `init.sql` gốc:

1. **`house`**: `(window_size, house_id, start_time)` PK, `idx_house_slice (house_id, window_size, slice)`, `avg_load FLOAT`, `updated_at DATETIME`. Ghi bởi **Aggregator**.
2. **`plug`**: `(window_size, house_id, household_id, plug_id, start_time)` PK, `slice INT`, `avg_load FLOAT`, `updated_at DATETIME`. Ghi bởi **Aggregator**.
3. **`house_pred_arima`**: `(window_size, house_id, start_time)` PK, `idx_pred_arima_slice (house_id, window_size, slice)`. Ghi bởi **ARIMA Worker**.
4. **`house_pred_debs2014`**: `(window_size, house_id, start_time)` PK, `idx_pred_debs_slice (house_id, window_size, slice)`. Ghi bởi **Predictor DEBS 2014**.
5. **`plug_pred_debs2014`**: `(window_size, house_id, household_id, plug_id, start_time)` PK. Ghi bởi **Predictor DEBS 2014**.
6. **`house_pred_mangal`**: `(window_size, house_id, start_time)` PK, `idx_pred_mangal_slice (house_id, window_size, slice)`, có thêm `weight FLOAT`. Ghi bởi **Predictor Mangal**.
7. **`config`**: `id VARCHAR(100)` PK, `value LONGTEXT`. Seed mặc định:
   - `checkpoint = '0'`
   - `arima_params = '{"0": [1, 0, 1], ..., "39": [1, 0, 1]}'`

> **Lưu ý**: Không tạo thêm bảng thứ 8 cho cảnh báo bất thường hoặc nhật ký quản trị; nhật ký và sự kiện bất thường được lưu độc lập trong `./logs/`.

---

## 3. Quy trình Migration an toàn (`migrate-db.sh` / `migrate-db.ps1`)

Các biến môi trường đầu vào:
- Nguồn (chỉ đọc): `OLD_DB_HOST`, `OLD_DB_PORT`, `OLD_DB_NAME`, `OLD_DB_USER`, `OLD_DB_PASSWORD`.
- Đích: `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`.

Quy trình thực hiện từng bước:
1. **Kiểm tra kết nối nguồn & đích** trước khi thao tác.
2. **Kiểm tra dữ liệu đích đã tồn tại hay chưa**: Nếu các bảng `house`, `plug`, `house_pred_*` đã có bản ghi (hoặc `checkpoint != '0'`), script cảnh báo và yêu cầu người dùng xác nhận rõ ràng (`--force` hoặc nhập `yes`), tránh chạy lặp gây ghi đè ngoài ý muốn.
3. **Sao lưu database nguồn** thành tệp `.sql` vào `database/migrations/backups/` (chỉ đọc bằng `mysqldump --single-transaction --no-tablespaces`), tuyệt đối không ghi hay xóa dữ liệu trên database cũ.
4. **Tạo database đích & khởi tạo schema** từ `database/init.sql` (nếu chưa có).
5. **Sao chép dữ liệu thực tế** từ backup sang database đích, xử lý `INSERT ... ON DUPLICATE KEY UPDATE` / `REPLACE` hợp lệ cho bản ghi seed `config` để không bị nhân đôi hoặc lỗi khóa chính.
6. **Đối chiếu hậu kiểm**: In bảng so sánh số lượng bản ghi của cả 7 bảng và giá trị `checkpoint`, `arima_params` giữa nguồn và đích.

---

## 4. Hướng dẫn Backup & Restore thủ công

### Backup database mới
```bash
docker compose exec -T mysql mysqldump -u"$DB_USER" -p"$DB_PASSWORD" --single-transaction "$DB_NAME" > database/migrations/backups/backup_$(date +%Y%m%d_%H%M%S).sql
```

### Restore database mới
```bash
docker compose exec -T mysql mysql -u"$DB_USER" -p"$DB_PASSWORD" "$DB_NAME" < database/migrations/backups/<ten_file_backup>.sql
```
