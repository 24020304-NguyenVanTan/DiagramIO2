# Hướng dẫn triển khai đo lường cho DiagramIO – Phase 2

**Trạng thái:** Đã hoàn thành cả năm bước. Ngày 09/12/2026, nhóm đo lại ở 10, 50 và 100 người dùng, rồi đối chiếu số liệu Locust, Prometheus và HikariCP. [Kết quả baseline](do-luong/baseline-compose/README.md) · [Báo cáo nghiệm thu](do-luong/buoc-5/README.md)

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

**Kiểm tra trên máy phát triển.** Khi chạy Java trực tiếp với profile `monitoring`, gọi health để tạo một mẫu HTTP rồi đọc các chỉ số ở cổng quản trị trên loopback.

```powershell
Invoke-RestMethod http://127.0.0.1:8080/api/v1/health
$metrics = Invoke-RestMethod http://127.0.0.1:9091/actuator/prometheus -Headers @{ Accept = "text/plain" }
$metrics -split "\n" | Select-String '^(http_server_requests_seconds_(bucket|count)|hikaricp_connections_(active|max|pending))\{'
```

## Bước 3. Nối Prometheus với từng bản backend

Chạy các lệnh sau từ thư mục gốc của repo. Tệp Compose bổ sung bật Spring profile `monitoring` trên backend và khởi động Prometheus trên cùng mạng Docker. Lệnh Compose mặc định ở README vẫn dùng cấu hình dành cho chạy API thông thường. [Compose bổ sung](../docker-compose.monitoring.yml)

```powershell
$compose = @('-f', 'docker-compose.yml', '-f', 'docker-compose.monitoring.yml')
docker compose @compose up -d --build
```

Prometheus hỏi DNS của Docker để lấy các địa chỉ IP của service `app` mỗi 5 giây, rồi đọc `GET /actuator/prometheus` trên cổng 9091 của từng IP mỗi 5 giây. Cổng này chỉ nằm trong mạng Compose. Các container trên mạng có thể đọc số liệu mà không cần JWT. Nginx tiếp tục chuyển yêu cầu nghiệp vụ đến cổng 8080. Giao diện Prometheus được gắn với loopback của máy chạy Docker, mặc định ở cổng 9090 (có thể đổi bằng `PROMETHEUS_PORT`). [Cấu hình thu thập](../monitoring/prometheus.yml)

1. Mở [trang Targets](http://127.0.0.1:9090/targets) và chờ target của job `diagramio` chuyển sang **UP**. Trong trang Query, chạy `up{job="diagramio"}`. Với một backend, kết quả phải có một chuỗi bằng 1.
2. Chạy `docker compose @compose up -d --scale app=2`. Sau khi cả hai backend sẵn sàng, cùng truy vấn phải có hai nhãn `instance` khác nhau và cả hai bằng 1. Truy vấn `hikaricp_connections_max{job="diagramio"}` xác nhận Prometheus đã lưu được số liệu ứng dụng từ cả hai.
3. Qua Nginx, gọi `GET /api/v1/health` để kiểm tra API. Gọi `GET /actuator/prometheus` trên cùng cổng và xác nhận phản hồi không chứa số liệu. Chỉ trình thu thập trong mạng Docker cần truy cập cổng 9091.
4. Khi kết thúc lượt đo, chạy `docker compose @compose down` để dừng stack. Nếu cần lưu kết quả, xuất dữ liệu cần dùng trước khi dỡ container Prometheus.

**Kết quả xác minh trên Docker Compose:** Với một backend, Prometheus trả về một target `UP`. Sau khi tăng lên hai, Prometheus trả về hai giá trị `up = 1` và hai chuỗi `hikaricp_connections_max` ứng với hai instance. Qua Nginx, yêu cầu ẩn danh đến health trả HTTP 200, còn yêu cầu đến endpoint số liệu trả HTTP 401.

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

### Kết quả thực đo ngày 09/12/2026

Lượt thử chạy trên một backend ở commit `4bb39c2` trong project Compose riêng. Để tái lập, đăng nhập, tạo sơ đồ, tạo và mở một link xem. Gửi một lần sửa hợp lệ rồi gửi lại phiên bản cũ để khởi tạo cả hai chuỗi đếm `200` và `409`. Chờ 65 giây để lấy đủ mẫu và tách các thao tác chuẩn bị khỏi cửa sổ truy vấn một phút.

Từ **11:52:08 đến 11:52:32 (UTC+7)**, gửi bốn đợt cập nhật. Mỗi đợt gồm ba lần lưu bằng phiên bản mới nhất và một lần lưu bằng phiên bản cũ, sau đó nghỉ sáu giây để Prometheus kịp thu thập. Đọc ba truy vấn PromQL ở trên tại cùng thời điểm kết thúc, rồi đọc lại sơ đồ để xác nhận tiêu đề, nội dung và phiên bản vẫn khớp với lần lưu thành công cuối cùng (phiên bản 14).

| Phép đối chiếu | Kết quả |
|---|---|
| Bộ đếm `PUT /api/v1/diagrams/{id}` | HTTP 200 tăng từ 1 lên 13, HTTP 409 tăng từ 1 lên 5. Chênh lệch khớp đủ 12 lần lưu thành công và 4 lần bị từ chối. |
| Tỷ lệ lỗi HTTP | PromQL trả 25,00%, khớp với 4/16 yêu cầu. Cả bốn lỗi đều là xung đột phiên bản được tạo chủ đích. |
| Thông lượng và độ trễ của PUT | `rate(...[1m])` trả 0,291 yêu cầu/giây. p95 ước tính từ histogram là 44,86 ms. Đây là kết quả kiểm tra truy vấn với lưu lượng nhỏ. |
| Nhãn route | Prometheus ghi `/api/v1/diagrams/{id}` và `/api/v1/shares/{token}`. Đã kiểm tra các giá trị nhãn `uri` không chứa ID hoặc token thật của lượt thử. |
| Pool PostgreSQL | Target `172.20.0.4:9091` báo `up = 1`. Cả năm mẫu của `HikariPool-1` ghi nhận 0 kết nối đang dùng, giới hạn 10 và 0 yêu cầu chờ. Giao dịch ngắn có thể hoàn tất giữa hai lần lấy mẫu. |

![Số kết nối và số yêu cầu chờ tại năm thời điểm thu thập](do-luong/buoc-4/pool.png)

[CSV gốc của năm mẫu pool, kèm thời điểm và nhãn instance](do-luong/buoc-4/pool.csv)

## Bước 5. Chạy lại tải và nghiệm thu

Lặp lại bước 1 với đo lường đã bật. Lấy p95 phía client từ Locust và p95 phía server từ Prometheus trong cùng khoảng tải ổn định. Với cửa sổ PromQL `[1m]`, bắt đầu đọc sau ít nhất một phút ở mức tải đang xét để tránh lẫn mẫu của mức trước. Ghi cả chi phí thu thập nếu Prometheus dùng chung máy 4 vCPU với ứng dụng.

**Kết quả nghiệm thu.** Trong ba lượt chính thức sau khi bật monitoring, CSV Locust ghi nhận 251.601 yêu cầu và 0 lỗi. Chênh lệch thông lượng lớn nhất ở mức 50 người: từ 994,98 xuống 573,98 yêu cầu/giây, trong khi p95 toàn lượt tăng từ 26 lên 71 ms. Mỗi cấu hình được đo một lần nên chưa thể xác định riêng ảnh hưởng của monitoring.

Ở mức 100 người, p95 toàn lượt vẫn là 140 ms. Trong phút tải ổn định, p95 của riêng API khôi phục là 126 ms phía client và 9,1 ms phía server. Pool đạt tối đa 5/10 kết nối đang dùng và không ghi nhận yêu cầu chờ trong các mẫu 5 giây. [Bảng trước/sau, truy vấn, cửa sổ đo và CSV theo từng API](do-luong/buoc-5/README.md)

Ở lượt trước khi tích hợp, ghi “chưa thu thập” cho các chỉ số nội bộ. Với lượt sau, nếu p95 của API khôi phục tăng cùng lúc pool gần đầy và `pending` tăng liên tiếp, hãy kiểm tra thời gian giữ kết nối, truy vấn và giao dịch khôi phục. Nếu p95 tăng trong khi pool còn dư, dữ liệu hiện có chưa đủ để quy nguyên nhân cho pool. Các đợt chờ ngắn hơn chu kỳ lấy mẫu có thể không xuất hiện trên đồ thị.

**Điều kiện nghiệm thu:** Nhóm có thể chọn một mức tải, chỉ ra API nào chậm, đọc tỷ lệ lỗi và trạng thái pool trong cùng khoảng thời gian, rồi đối chiếu với kết quả Locust. Lưu tệp thống kê, khoảng thời gian và truy vấn đã dùng cùng báo cáo để người khác tái lập phép đo.
