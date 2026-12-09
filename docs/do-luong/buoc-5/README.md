# Bước 5 · Kiểm thử tải sau khi bật monitoring

Ngày 2026-12-09, chạy lại kịch bản bước 1 trên một backend có Actuator, Micrometer và một Prometheus thu thập mỗi 5 giây. Mọi thời điểm dưới đây dùng UTC+7.

## Kết quả Locust trong toàn lượt

| Người dùng | Khoảng chạy sau | RPS trước → sau | Chênh lệch RPS | p95 trước → sau (ms) | p99 trước → sau (ms) | Yêu cầu lỗi/tổng sau |
|---:|---|---:|---:|---:|---:|---:|
| 10 | 13:16:33–13:19:34 | 272.62 → 243.17 | -10.8% | 21 → 29 | 26 → 38 | 0/43337 |
| 50 | 13:19:34–13:22:36 | 994.98 → 573.98 | -42.3% | 26 → 71 | 35 → 90 | 0/102607 |
| 100 | 13:22:36–13:25:37 | 711.24 → 592.97 | -16.6% | 140 → 140 | 170 → 160 | 0/105657 |

Các dòng so sánh cùng loại số liệu: dòng `Aggregated` trong lần ghi CSV cuối cùng của mỗi lượt 3 phút, gồm giai đoạn đăng nhập và tăng tải. Cả ba lượt baseline ghi nhận 0 lỗi. Riêng p95 của thao tác khôi phục ở phía client trên toàn lượt: 10 người: 24 → 33 ms; 50 người: 27 → 75 ms; 100 người: 130 → 120 ms. [CSV trước khi tích hợp](../baseline-compose/README.md) · [CSV 10 người](u10_stats.csv) · [CSV 50 người](u50_stats.csv) · [CSV 100 người](u100_stats.csv)

## Đối chiếu trong một phút tải ổn định

Mỗi lượt lấy đúng 60 giây từ giây 90 đến giây 150 sau sự kiện Locust `test_start`. Client đếm các yêu cầu hoàn thành trong cửa sổ này, làm tròn thời gian đến ms và lấy phân vị theo thứ hạng. Prometheus đánh giá các truy vấn `rate(...[1m])` và `histogram_quantile` ở cuối cửa sổ. p95 server là giá trị ước tính theo bucket. p95 client bao gồm cả đường đi qua Nginx. Các yêu cầu đăng nhập hoàn tất khi tăng tải nên không thuộc bảng xếp hạng ở phút này.

| Người dùng | Cửa sổ | p95 khôi phục client / server (ms) | API có p95 server cao nhất | HTTP 4xx + 5xx | Active cao nhất / giới hạn | Pending cao nhất |
|---:|---|---:|---|---:|---:|---:|
| 10 | 13:18:05–13:19:05 | 33 / 15.2 | POST /api/v1/diagrams/{id}/versions/{version_id}/restore (15.2 ms) | 0.00% | 4/10 | 0 |
| 50 | 13:21:06–13:22:06 | 75 / 10.5 | POST /api/v1/diagrams/{id}/versions (10.7 ms) | 0.00% | 8/10 | 0 |
| 100 | 13:24:08–13:25:08 | 126 / 9.1 | POST /api/v1/diagrams/{id}/versions (9.3 ms) | 0.00% | 5/10 | 0 |

Pool trong bảng là HikariCP của instance phục vụ lượt đo. Hai giá trị cao nhất là cực đại **quan sát được** tại các lần scrape, mỗi 5 giây. Baseline chưa thu các chỉ số phía server. [Chi tiết sáu API trong từng cửa sổ](steady-endpoints.csv) · [Mẫu pool theo thời điểm và instance](pool.csv) · [Truy vấn PromQL HTTP và pool](../../do-luong-phase-2.md#bước-4-kiểm-tra-ba-nhóm-chỉ-số-bằng-lưu-lượng-nhỏ)

## Chi phí của tiến trình thu thập

| Người dùng | CPU Prometheus trung bình (% của một lõi) | RAM thường trú đầu → cuối cửa sổ (MiB) |
|---:|---:|---:|
| 10 | 0.13% | 79.11 → 79.11 |
| 50 | 0.08% | 79.49 → 79.61 |
| 100 | 0.08% | 80.12 → 80.99 |

Đọc `process_cpu_seconds_total` và `process_resident_memory_bytes` từ `/metrics` của chính Prometheus tại hai đầu cửa sổ. CPU bằng chênh lệch thời gian CPU chia thời gian thực. Phép đo này chỉ bao quát tiến trình Prometheus. Micrometer tiêu thụ tài nguyên trong JVM của backend. Mỗi cấu hình được chạy một lần vào hai ngày khác nhau, vì vậy chênh lệch RPS và p95 là quan sát của cặp lượt thử, chưa thể quy toàn bộ cho monitoring. [Số liệu tiến trình gốc](prometheus-process.csv)

## Điều kiện để chạy lại

- Nhánh `codex/phase2-observability` tại `11521df`, image backend đã kiểm tra ở bước 3–4 (`sha256:f238b16501fa717107b4e683051f65a28da8742d8685c14e481a95c3465be3e1`). Docker Desktop Engine 29.9.2, 12 CPU logic, 7.61 GiB RAM cho Docker. Một backend Java 21, Nginx 1.27.5, PostgreSQL 15.20, pool tối đa 10 và Prometheus 3.5.0 chạy trên cùng Docker Desktop.
- Dùng project riêng với volume PostgreSQL mới. Đăng ký 100 tài khoản thử, kiểm tra từng phản hồi 201. Khởi tạo cùng kịch bản Locust 2.37.14, Python 3.12.7 và cùng cổng Nginx `127.0.0.1:18089` như bước 1. SHA-256 của phần kịch bản nghiệp vụ trước khi gắn bộ ghi cửa sổ là `9eed9e513f7112b39b3b41cc995ccf105ac20e197caf762601b9643f13bcce05`.
- Làm nóng 13:15:31–13:16:33 trong 60 giây với 10 người, tăng 2 người/giây. Sau đó lần lượt chạy 10, 50, 100 người, tăng 10 người/giây, mỗi mức 3 phút. Giữ dữ liệu và JVM xuyên suốt. Các tham số nghỉ, nội dung request và thứ tự thao tác theo notebook gốc.
- Để thu cùng cửa sổ, nối phần [ghi nhận sự kiện Locust](window_observer.py) vào cuối locustfile của bước 1. Khi chạy tại thư mục gốc, tạo thư mục `target/step5-results` trước và trỏ biến môi trường `PROMETHEUS_URL` đến giao diện Prometheus (lượt này dùng `http://127.0.0.1:19095`). Dùng lệnh Locust của [bước 1](../baseline-compose/README.md) rồi đánh giá ba truy vấn HTTP ở bước 4 với tham số `time` bằng mốc cuối cửa sổ. Cho pool, truy vấn `{job="diagramio",__name__=~"hikaricp_connections_(active|max|pending)"}[1m]` tại cùng mốc. Kiểm tra `min_over_time(up{job="diagramio"}[1m]) == 1` cho đúng instance.

Lịch sử số liệu phía client của toàn lượt: [10 người](u10_stats_history.csv), [50 người](u50_stats_history.csv), [100 người](u100_stats_history.csv).
