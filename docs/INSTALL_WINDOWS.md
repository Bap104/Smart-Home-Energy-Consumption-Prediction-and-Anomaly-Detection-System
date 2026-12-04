# Hướng Dẫn Cài Đặt Trên Windows 10 / Windows 11

## 1. Yêu cầu hệ thống
- Windows 10 (21H2+) hoặc Windows 11 (64-bit, kiến trúc `x86_64` / `amd64`).
- **Docker Desktop for Windows** bật backend **WSL2**.
- PowerShell 5.1+ hoặc PowerShell 7 (hoặc Command Prompt để chạy `.bat`).

---

## 2. Lưu ý về Line Endings (CRLF / LF)
- Dự án đã cấu hình sẵn `.gitattributes` để các tệp `.sh`, `Dockerfile`, `.sql` giữ định dạng `LF` (chạy bên trong container Linux), còn `.bat` và `.ps1` dùng `CRLF`.
- Nếu clone bằng Git trên Windows, khuyến nghị bật:
```powershell
git config --global core.autocrlf false
```

---

## 3. Các bước cài đặt

### Bước 1: Kiểm tra Docker Desktop
Mở PowerShell và chạy:
```powershell
docker --version
docker compose version
docker info
```

### Bước 2: Di chuyển vào thư mục dự án
```powershell
cd C:\duong-dan\toi\smart-home-energy-system
```

### Bước 3: Tạo tệp cấu hình `.env`
```powershell
Copy-Item .env.example .env
```
Mở `.env` bằng Notepad / VS Code và cập nhật đầy đủ các mật khẩu bảo mật.

### Bước 4: Build và khởi động hệ thống
Chạy bằng PowerShell:
```powershell
docker compose build
.\start.ps1
```
Hoặc nhấp đúp / chạy `start.bat` trong Command Prompt.

### Bước 5: (Tùy chọn) Migration dữ liệu từ database cũ
```powershell
.\migrate-db.ps1
```

### Bước 6: Phát luồng dữ liệu thử nghiệm
```powershell
.\stream.ps1 -Speedup 10.0
```
Hoặc:
```cmd
stream.bat 10.0
```
