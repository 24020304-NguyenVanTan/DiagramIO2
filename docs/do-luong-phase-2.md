# Hướng dẫn triển khai đo lường cho DiagramIO – Phase 2

**Trạng thái:** Đã đo baseline ở bước 1 và kiểm tra ứng dụng xuất số liệu ở bước 2. Bước 3–5 là kế hoạch kết nối Prometheus và chạy lại tải. [Kết quả và CSV của ba mức tải](do-luong/baseline-compose/README.md)

Ở mức 50 người dùng, README ghi nhận p95 tổng là 46 ms. Khi tăng lên 100 người dùng, p95 lên 110 ms dù cả hai lượt đều ghi nhận 0% lỗi. Muốn giải thích hiện tượng này, nhóm cần biết API nào chậm lên và tại thời điểm đó có yêu cầu nào đang chờ kết nối PostgreSQL. Đây là mục tiêu của hạng mục **Đo lường** ở mục 7. [Kịch bản và kết quả ban đầu](../README.md#6-kiểm-thử-tải-trên-kaggle)

## Bước 1. Ghi lại mốc trước khi thay đổi

1. Ghi mã commit, môi trường chạy, phiên bản Java và PostgreSQL, số bản backend, số kết nối tối đa của pool và cấu hình Locust. README dùng PostgreSQL 16 trên Kaggle, còn Docker Compose trong repo dùng PostgreSQL 15. Nếu dùng Compose, hãy đo một mốc mới ngay trên Compose.
2. Chuẩn bị 100 tài khoản như mục 6. Mỗi người dùng ảo đăng nhập một lần, sau đó lặp lại chuỗi tạo sơ đồ → sửa → tạo bản chụp → khôi phục → tạo link → mở link. Giữ cùng dữ liệu ban đầu, tốc độ tăng tải, thời gian làm nóng và thời gian đo cho các lượt so sánh.
3. Chạy lần lượt 10, 50 và 100 người dùng. Lưu tệp thống kê Locust cùng thời điểm bắt đầu và kết thúc từng mức tải. Lấy tổng RPS từ tệp kết quả của chính lượt chạy. README có chênh lệch giữa phần nhận xét khoảng 600 RPS và dòng tổng khoảng 747 RPS ở 100 người dùng.

**Kiểm tra:** Mỗi mức tải có một kết quả Locust trước thay đổi, gồm RPS (yêu cầu/giây), p95 (thời gian mà 95% yêu cầu hoàn thành trong đó) và tỷ lệ lỗi.

## Bước 2. Cho ứng dụng xuất số liệu

Ứng dụng dùng Spring Boot Actuator và Micrometer Prometheus Registry, với phiên bản do Spring Boot quản lý. Bộ đếm HTTP có nhãn route, phương thức và mã trạng thái để tính thông lượng và tỷ lệ lỗi. Histogram lưu số lần xử lý theo các ngưỡng thời gian để tính p95. HikariCP cung cấp số kết nối đang dùng, giới hạn của pool và số yêu cầu chờ kết nối. [Khai báo thư viện](../pom.xml)

Bật profile khi chạy ứng dụng với PostgreSQL của dự án trên máy phát triển:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=monitoring"
```

Profile mặc định tắt các endpoint Actuator. Profile `monitoring` mở riêng endpoint đọc số liệu tại `127.0.0.1:9091`. Health check nghiệp vụ vẫn dùng cổng API tại `/api/v1/health`. [Cấu hình mặc định](../src/main/resources/application.yml) · [Profile monitoring](../src/main/resources/application-monitoring.yml)

**Kiểm tra trên máy phát triển.** Trong một cửa sổ PowerShell khác, dùng access token còn hạn từ API đăng nhập trong biến `$accessToken`. Gọi health trước để phát sinh dữ liệu HTTP, rồi đọc số liệu qua cổng quản trị với JWT theo cấu hình bảo mật hiện hành.

```powershell
Invoke-RestMethod http://127.0.0.1:8080/api/v1/health
$headers = @{ Authorization = "Bearer $accessToken"; Accept = "text/plain" }
$metrics = Invoke-RestMethod http://127.0.0.1:9091/actuator/prometheus -Headers $headers
$metrics -split "\n" | Select-String '^(http_server_requests_seconds_(bucket|count)|hikaricp_connections_(active|max|pending))\{'
```

Kiểm thử tích hợp dùng PostgreSQL Testcontainers đã xác nhận endpoint quản trị trả số liệu HTTP và HikariCP khi có JWT, trả 401 khi gọi ẩn danh và không xuất hiện trên cổng API. [Kiểm thử monitoring](../src/test/java/com/diagramio/e2e/MonitoringE2eTest.java)

## Bước 3. Nối Prometheus với từng bản backend

1. Trong Spring Security, cho phép Prometheus đọc đúng endpoint `GET /actuator/prometheus` trên cổng quản trị. Các API nghiệp vụ tiếp tục dùng quy tắc xác thực hiện tại. Kiểm tra cả đường vào qua Nginx vì đây là cổng mà người dùng thực sự truy cập. [SecurityConfig](../src/main/java/com/diagramio/config/SecurityConfig.java) · [Nginx](../nginx/nginx.conf)
2. Trong Compose, thêm dịch vụ Prometheus vào mạng `diagramio`, gắn tệp cấu hình bên dưới vào `/etc/prometheus/prometheus.yml` với quyền chỉ đọc và ánh xạ giao diện ra `127.0.0.1:9090:9090`. Có thể dùng Compose profile `monitoring` để bật dịch vụ cho lượt đo. Đồng thời bật **Spring** profile `monitoring` trên dịch vụ `app`; lựa chọn profile của Compose chỉ quyết định những container nào được chạy.
3. Trong container `app`, đặt `MANAGEMENT_SERVER_ADDRESS=0.0.0.0` để Prometheus kết nối được từ mạng Docker. Giữ cổng 9091 bên trong mạng này. Nếu chạy cả Java và Prometheus trực tiếp trên Kaggle, giữ địa chỉ loopback ở bước 2 và dùng target tĩnh `127.0.0.1:9091`.

Ví dụ tệp `monitoring/prometheus.yml` cho Compose:

```yaml
global:
  scrape_interval: 5s
scrape_configs:
  - job_name: diagramio
    metrics_path: /actuator/prometheus
    dns_sd_configs:
      - names: [app]
        type: A
        port: 9091
        refresh_interval: 5s
```

**Kiểm tra:** Sau khi triển khai, chạy `docker compose --profile monitoring up -d --build`. Trong Prometheus, truy vấn `up{job="diagramio"}` phải trả về giá trị 1 cho từng bản backend. Khi chạy hai bản bằng `--scale app=2`, phải thấy hai nhãn `instance` riêng. Qua cổng Nginx, `/api/v1/health` vẫn hoạt động và `/actuator/prometheus` không trả nội dung metrics. [Compose hiện tại](../docker-compose.yml)

## Bước 4. Kiểm tra ba nhóm chỉ số bằng lưu lượng nhỏ

Tạo một sơ đồ, cập nhật thành công, rồi gửi lại cập nhật với `version` cũ để tạo một phản hồi 409 có chủ đích. Dùng khoảng thời gian thử riêng để phản hồi này không lẫn vào lượt đo tải. Tên API trong nhãn `uri` phải có dạng mẫu như `/api/v1/diagrams/{id}`; tránh ghi ID hoặc token chia sẻ thật vào nhãn.

**Thời gian xử lý và thông lượng.** Truy vấn đầu trả về số yêu cầu mỗi giây theo API. Truy vấn sau trả p95 theo **mili giây**, cùng đơn vị với Locust. Cả hai cộng số liệu của các instance và bỏ health check định kỳ. Thay `0.95` bằng `0.99` để lấy p99.

```promql
sum by (method, uri) (
  rate(http_server_requests_seconds_count{job="diagramio",uri=~"/api/v1/.+",uri!="/api/v1/health"}[1m])
)
```

```promql
1000 * histogram_quantile(0.95,
  sum by (le, method, uri) (
    rate(http_server_requests_seconds_bucket{job="diagramio",uri=~"/api/v1/.+",uri!="/api/v1/health"}[1m])
  )
)
```

**Tỷ lệ lỗi HTTP.** Tính phần trăm phản hồi 4xx và 5xx trên tổng số yêu cầu đến các route nghiệp vụ mà Spring nhận diện. Có lưu lượng thành công và chưa phát sinh lỗi thì kết quả bằng 0%. Khi mẫu số bằng 0, khoảng đó chưa có lưu lượng để đánh giá. Đọc riêng nhãn `status` để phân biệt xung đột 409 với lỗi máy chủ 500. Locust còn ghi nhận lỗi kết nối hoặc yêu cầu bị chặn trước khi đến controller, nên ghi rõ nguồn của mỗi con số.

```promql
100 * (
  sum(rate(http_server_requests_seconds_count{job="diagramio",uri=~"/api/v1/.+",uri!="/api/v1/health",status=~"[45].."}[1m]))
  or vector(0)
) / sum(rate(http_server_requests_seconds_count{job="diagramio",uri=~"/api/v1/.+",uri!="/api/v1/health"}[1m]))
```

**Pool kết nối PostgreSQL.** Vẽ ba chỉ số dưới đây trên cùng trục thời gian, giữ riêng từng cặp nhãn `instance` và `pool`.

| Truy vấn | Ý nghĩa |
|---|---|
| `hikaricp_connections_active{job="diagramio"}` | Số kết nối ứng dụng đang sử dụng |
| `hikaricp_connections_max{job="diagramio"}` | Giới hạn số kết nối của pool |
| `hikaricp_connections_pending{job="diagramio"}` | Số yêu cầu đang chờ lấy kết nối tại thời điểm thu thập |

**Kiểm tra:** Sau vài lần lấy mẫu, xác nhận bộ đếm HTTP có cả mã thành công và mã 409, histogram có dữ liệu cho API cập nhật và các chỉ số pool có nhãn của đúng instance. Giá trị `pending = 0` là một phép đo hợp lệ. Nếu truy vấn không trả chuỗi số liệu nào, kiểm tra target, tên metric và profile trước khi diễn giải.

## Bước 5. Chạy lại tải và nghiệm thu

Lặp lại bước 1 với đo lường đã bật. Lấy p95 phía client từ Locust và p95 phía server từ Prometheus trong cùng khoảng tải ổn định. Với cửa sổ PromQL `[1m]`, bắt đầu đọc sau ít nhất một phút ở mức tải đang xét để tránh lẫn mẫu của mức trước. Ghi cả chi phí thu thập nếu Prometheus dùng chung máy 4 vCPU với ứng dụng.

| Mức tải | Lượt chạy | RPS Locust | p95 Locust (ms) | p95 server của API khôi phục (ms) | Lỗi HTTP (%) | Pool active/max và pending cao nhất theo instance |
|---|---|---:|---:|---:|---:|---|
| 10 / 50 / 100 | Điền một dòng mỗi mức và mỗi lượt trước/sau | | | | | |

Ở lượt trước khi tích hợp, ghi “chưa thu thập” cho các chỉ số nội bộ. Với lượt sau, nếu p95 của API khôi phục tăng cùng lúc pool gần đầy và `pending` tăng liên tiếp, hãy kiểm tra thời gian giữ kết nối, truy vấn và giao dịch khôi phục. Nếu p95 tăng trong khi pool còn dư, dữ liệu hiện có chưa đủ để quy nguyên nhân cho pool. Các đợt chờ ngắn hơn chu kỳ lấy mẫu có thể không xuất hiện trên đồ thị.

**Điều kiện nghiệm thu:** Nhóm có thể chọn một mức tải, chỉ ra API nào chậm, đọc tỷ lệ lỗi và trạng thái pool trong cùng khoảng thời gian, rồi đối chiếu với kết quả Locust. Lưu tệp thống kê, khoảng thời gian và truy vấn đã dùng cùng báo cáo để người khác tái lập phép đo.
