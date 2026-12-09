# Báo cáo so sánh khả năng đo lường của DiagramIO

Ở Phase 1, nhóm dùng Locust để biết người dùng chờ bao lâu và bao nhiêu yêu cầu thất bại. Phiên bản hiện tại bổ sung số liệu từ bên trong từng backend. Nhóm có thể chọn một API, đối chiếu độ trễ phía client với độ trễ phía server trong cùng một phút, rồi kiểm tra xem ứng dụng có đang chờ kết nối PostgreSQL hay không.

## Phase 1 và hiện tại đo được gì?

| Câu hỏi | Phase 1 | Hiện tại |
|---|---|---|
| Dịch vụ có phản hồi không? | Health check `GET /api/v1/health`. | Health check vẫn phục vụ qua Nginx. Prometheus còn báo `up` cho từng instance, giúp phát hiện một bản backend mất kết nối với trình thu thập. |
| API nào chậm? | Locust báo RPS, p95 và p99 theo yêu cầu mà client gửi. | Có thêm histogram thời gian xử lý HTTP theo phương thức và mẫu đường dẫn. Nhóm có thể so sánh p95 hai phía cho cùng thao tác và cửa sổ thời gian. |
| Yêu cầu nào bị lỗi? | Locust đếm yêu cầu thất bại trong kịch bản tải. | Bộ đếm phía server có nhãn mã HTTP. Trong lượt kiểm chứng, 12 lần lưu thành công và 4 lần cố ý gửi phiên bản cũ làm hai bộ đếm `200` và `409` tăng tương ứng 12 và 4. |
| Backend có phải chờ kết nối CSDL? | Báo cáo tải ghi nhận tỷ lệ lỗi và độ trễ phía client. | HikariCP cung cấp số kết nối đang dùng (`active`), giới hạn (`max`) và số yêu cầu đang chờ (`pending`) theo từng instance và pool. |

## Những nâng cấp tạo ra khả năng đo mới

1. **Bổ sung Spring Boot Actuator và Micrometer Prometheus Registry.** Actuator cung cấp endpoint xuất số liệu. Micrometer ghi nhận HTTP và HikariCP, gắn nhãn đường dẫn dạng `/api/v1/diagrams/{id}` thay cho ID cụ thể. [Phụ thuộc Maven](../../pom.xml)
2. **Tách cổng quản trị và bật histogram trong profile `monitoring`.** Profile mặc định tắt các endpoint Actuator. Khi bật đo lường, ứng dụng xuất `GET /actuator/prometheus` trên cổng 9091. Spring Security cho phép Prometheus đọc endpoint này. Qua cổng API của Nginx, yêu cầu ẩn danh đến đường dẫn đó trả 401. [Cấu hình mặc định](../../src/main/resources/application.yml) · [Profile monitoring](../../src/main/resources/application-monitoring.yml) · [Quy tắc truy cập](../../src/main/java/com/diagramio/config/SecurityConfig.java)
3. **Thu thập độc lập từ mỗi bản backend.** Prometheus tìm các địa chỉ của service `app` qua DNS Docker và lấy mẫu mỗi 5 giây. Khi tăng từ một lên hai bản backend, phép kiểm tra ghi nhận hai target `UP` và hai chuỗi số liệu pool riêng. Từ thư mục gốc, chạy `docker compose -f docker-compose.yml -f docker-compose.monitoring.yml up -d --build` rồi mở [trang Targets](http://127.0.0.1:9090/targets). [Compose cho monitoring](../../docker-compose.monitoring.yml) · [Cấu hình Prometheus](../../monitoring/prometheus.yml)

Các thay đổi như virtual threads, truy vấn danh sách bỏ cột `data` và chạy nhiều backend sau Nginx đã có ở commit `80b8fd5`, trước khi tích hợp monitoring. Bảng dưới dùng mốc đó để đối chiếu hai lượt Docker Compose. [Thay đổi từ mã nguồn Phase 1 đến mốc Compose](https://github.com/24020304-NguyenVanTan/DiagramIO2/compare/9f86c3a...80b8fd5)

## Kết quả kiểm thử tải

Mỗi ô ghi **số yêu cầu mỗi giây (RPS) / p95 phía client (ms)**. Cột Phase 1 lấy từ các dòng tổng trong báo cáo Kaggle, chạy với 4 vCPU và PostgreSQL 16. Hai cột Compose dùng Docker Desktop với 12 CPU logic, PostgreSQL 15.20, một backend và Nginx. Hai lượt Compose cùng dùng 100 tài khoản mẫu, làm nóng 60 giây rồi chạy cùng kịch bản Locust 3 phút mỗi mức tải. [Số liệu Phase 1](https://github.com/24020304-NguyenVanTan/DiagramIO2/blob/9f86c3a/README.md#6-kiểm-thử-tải-trên-kaggle) · [Điều kiện và CSV mốc Compose](baseline-compose/README.md)

| Người dùng đồng thời | Phase 1 trên Kaggle | Compose trước monitoring · 08/12/2026 | Compose bật monitoring · 09/12/2026 |
|---:|---:|---:|---:|
| 10 | 329,78 / 7 | 272,62 / 21 | 243,17 / 29 |
| 50 | 736,22 / 46 | 994,98 / 26 | 573,98 / 71 |
| 100 | 747,49 / 110 | 711,24 / 140 | 592,97 / 140 |

Ba lượt hiện tại ghi nhận **251.601 yêu cầu, 0 lỗi**. Giữa hai lần chạy Compose, thông lượng giảm lần lượt 10,8%, 42,3% và 16,6%. Mỗi cấu hình được đo một lần, vào hai ngày khác nhau. Số liệu chưa đủ để quy chênh lệch cho monitoring hoặc kết luận phiên bản hiện tại nhanh hơn Phase 1. [Kết quả Locust và số liệu thu thập tại commit nghiệm thu](https://github.com/24020304-NguyenVanTan/DiagramIO2/tree/1b6f23433ac582725e2fd4f1696c348184db489a/docs/do-luong/buoc-5)

## Ví dụ chẩn đoán từ số liệu mới

Đối với riêng **API khôi phục phiên bản**, nhóm đo từ giây 90 đến giây 150 của mỗi lượt. Locust lấy p95 từ các yêu cầu hoàn tất trong phút đó. Prometheus ước tính p95 phía server từ histogram của cùng phút. Pool được lấy mẫu 5 giây một lần.

| Người dùng | p95 client (ms) | p95 server (ms) | Kết nối đang dùng cao nhất / giới hạn | Số yêu cầu chờ cao nhất |
|---:|---:|---:|---:|---:|
| 10 | 33 | 15,2 | 4/10 | 0 |
| 50 | 75 | 10,5 | 8/10 | 0 |
| 100 | 126 | 9,1 | 5/10 | 0 |

Ở mức 100 người dùng, client ghi nhận p95 là **126 ms** dù p95 xử lý tại backend là **9,1 ms**. Các mẫu pool không ghi nhận yêu cầu chờ. Kết quả này giúp thu hẹp điều tra sang đường đi giữa Locust, Nginx và backend trước khi quyết định tăng pool. Hai giá trị p95 thuộc hai phân phối riêng, nên phép trừ chúng không cho biết chính xác thời gian ở Nginx. Các đợt chờ ngắn giữa hai lần lấy mẫu cũng có thể bị bỏ sót.
