# Bước 1 · Mốc hiệu năng trước khi bật đo lường

Đã chạy một lượt làm nóng và ba lượt Locust trên Docker Compose cục bộ ngày 2026-12-08. Các số liệu bên dưới lấy từ dòng `Aggregated` của từng tệp CSV. Thời gian tính theo UTC+7, từ lúc gọi đến lúc tiến trình Locust kết thúc, bao gồm thời gian tăng tải.

| Người dùng / CSV gốc | Bắt đầu–kết thúc | Tổng yêu cầu | RPS | p95 (ms) | p99 (ms) | Yêu cầu lỗi |
|---:|---|---:|---:|---:|---:|---:|
| [10](u10_stats.csv) | 10:37:38–10:40:39 | 48,703 | 272.62 | 21 | 26 | 0 (0.00%) |
| [50](u50_stats.csv) | 10:40:39–10:43:39 | 177,977 | 994.98 | 26 | 35 | 0 (0.00%) |
| [100](u100_stats.csv) | 10:43:39–10:46:41 | 127,274 | 711.24 | 140 | 170 | 0 (0.00%) |

Bấm số người dùng để xem chi tiết từng endpoint. Locust ghi CSV định kỳ. Bảng dùng lần ghi CSV cuối cùng của mỗi lượt, nên số yêu cầu có thể thấp hơn dòng tổng in ra khi tiến trình dừng. Xem diễn biến trong [lượt 10 người](u10_stats_history.csv), [lượt 50 người](u50_stats_history.csv) và [lượt 100 người](u100_stats_history.csv).

Từ 50 lên 100 người dùng, thông lượng giảm khoảng 28,5% và p95 tăng từ 26 lên 140 ms. Cả ba lượt đều ghi nhận 0 lỗi. Bước 5 sẽ dùng các mốc này để đối chiếu với độ trễ trong backend và số yêu cầu chờ kết nối tại cùng mức tải.

## Điều kiện của lượt đo

- Commit backend `80b8fd5bcb75049904a08e592340b2dceca2d1c1`, nhánh `codex/phase2-observability`. Backend dùng cấu hình gốc trước Actuator và Prometheus. Số liệu độ trễ và lỗi do Locust ghi ở phía client. Số kết nối active/pending chưa được thu thập.
- Docker Engine 29.9.2 trên Docker Desktop, 12 CPU logic và 7.61 GiB RAM cấp cho Docker. Một backend chạy openjdk 21.0.13.1 2026-11-17 LTS với virtual threads, qua Nginx 1.27.5, PostgreSQL 15.20. HikariCP dùng giới hạn mặc định 10 kết nối mỗi instance. Locust 2.37.14 chạy một tiến trình trên Windows với Python 3.12.7.
- JAR được đóng gói từ bản xuất Git của đúng commit, dùng Maven Wrapper với JDK 25 và tùy chọn biên dịch `release 21`, sau đó chạy trên JRE 21 theo Dockerfile của dự án.
- Project Compose riêng `diagramio-step1`, volume PostgreSQL riêng khởi tạo bằng Flyway. Đăng ký thành công 100 tài khoản thử ngoài tài khoản mẫu của migration. Bắt đầu từ bộ dữ liệu mới và giữ dữ liệu phát sinh từ warm-up tới hết mức 100 người như notebook. Khi chạy lượt “sau”, tái tạo cùng trình tự từ một bộ dữ liệu mới.
- Locust gọi Nginx ở `http://127.0.0.1:18089`. Mỗi người ảo chọn ngẫu nhiên một trong 100 tài khoản, đăng nhập một lần rồi lặp tạo → sửa → lưu mốc → khôi phục → tạo link view → mở link. Thời gian nghỉ ngẫu nhiên 10–50 ms sau mỗi task. Mỗi lượt chính thức gồm cả đăng nhập và tăng tải.
- Dùng nguyên nội dung locustfile từ ô `%%writefile locustfile.py` của [notebook ở mục 6 README](https://www.kaggle.com/code/minhwayne/diagramio). SHA-256 của nội dung UTF-8 sau khi bỏ dòng magic là `9eed9e513f7112b39b3b41cc995ccf105ac20e197caf762601b9643f13bcce05`.

## Lặp lại ở bước 5

1. Dùng cùng cấu hình Docker, một backend và cùng phiên bản Locust. Trong một project có volume PostgreSQL mới, đăng ký 100 tài khoản bằng ô seed của notebook, đổi địa chỉ đích sang API cục bộ. Kiểm tra đủ 100 lần tạo tài khoản thành công.
2. Chạy lệnh dưới với `locustfile.py` trích từ notebook. Giữ nguyên một tiến trình backend và cùng database trong cả bốn lượt. Warm-up thực tế diễn ra lúc 10:36:37–10:37:38.

```powershell
locust -f locustfile.py --host http://127.0.0.1:18089 --headless -u 10 -r 2 --run-time 60s
foreach ($users in 10, 50, 100) {
    locust -f locustfile.py --host http://127.0.0.1:18089 --headless -u $users -r 10 --run-time 3m --csv "u$users"
}
```

3. So sánh cùng mức tải và cùng endpoint. Mỗi mức ở đây mới có một lần đo. Khác biệt phần cứng, phiên bản PostgreSQL và đường đi qua Nginx khiến số liệu Kaggle trong README chỉ phù hợp để tham khảo.
