# DiagramIO · Báo cáo đo lường Phase 1 và Phase 2

Ở **100 người dùng đồng thời**, Phase 2 đạt **794,58 yêu cầu/giây**, cao hơn **6,30%** so với Phase 1. Thời gian phản hồi p95 giảm từ **110 xuống 100 ms**. Kết quả phụ thuộc vào mức tải. Phase 2 cũng cải thiện ở 50 người dùng, nhưng xử lý ít yêu cầu hơn và phản hồi chậm hơn ở 10 người dùng.

## 1. Cấu hình và nguồn số liệu

Bảng dưới mô tả cấu hình Phase 1 dùng làm chuẩn khi đối chiếu hai phiên bản.

| Thành phần | Cấu hình tham chiếu để chạy lại |
|---|---|
| Máy và phần mềm | Một Kaggle Notebook CPU, 4 vCPU, 31 GB RAM. Java 21, PostgreSQL 16, Locust headless trên Python 3.13. |
| Đường đi của yêu cầu | Locust, một tiến trình Spring Boot và PostgreSQL cùng chạy trên máy Kaggle. Locust gọi trực tiếp API tại `http://localhost:8080`. |
| Dữ liệu và thao tác | Tạo trước 100 tài khoản. Mỗi người dùng ảo đăng nhập một lần, rồi lặp chuỗi tạo sơ đồ → sửa → lưu phiên bản → khôi phục → tạo link chia sẻ → mở link. |
| Mức tải | Làm nóng 60 giây với 10 người dùng, tăng 2 người/giây. Sau đó đo lần lượt 10, 50 và 100 người dùng đồng thời, 3 phút mỗi mức, tăng 10 người/giây đến mức đích. |

**Phase 1.** Số liệu lấy từ các dòng tổng ở mục 6 của README. Tài liệu ghi nhận mã nguồn chạy benchmark là commit `ca41f27`. [Báo cáo gốc, mục 6](https://github.com/24020304-NguyenVanTan/DiagramIO2/blob/9f86c3a/README.md#6-kiểm-thử-tải-trên-kaggle) · [Notebook Phase 1](https://www.kaggle.com/code/minhwayne/diagramio)

**Phase 2.** Nguồn là bảng Locust trong ảnh kết quả sau cải tiến do nhóm cung cấp. Ảnh thể hiện các API, ba mức tải và kết quả phía client. Để xác nhận hai lượt chạy có cùng phần cứng, thời lượng, số tiến trình backend và xác định commit cùng trạng thái Prometheus của lượt Phase 2, cần nhật ký phiên chạy.

## 2. So sánh kết quả tổng thể

RPS là số yêu cầu xử lý mỗi giây. p95 và p99 là ngưỡng thời gian mà lần lượt 95% và 99% yêu cầu hoàn tất trong thời gian đó hoặc nhanh hơn. Bảng dùng dòng tổng của mỗi lượt. Cột thay đổi RPS tính theo `(RPS Phase 2 − RPS Phase 1) / RPS Phase 1 × 100%`.

| Người dùng | RPS Phase 1 | RPS Phase 2 | Thay đổi RPS | p95 Phase 1 → 2 (ms) | p99 Phase 1 → 2 (ms) | Tỉ lệ lỗi Phase 1 → 2 |
|---:|---:|---:|---:|---:|---:|---:|
| 10 | 329,78 | 299,19 | −9,28% | 7 → 12 | 9 → 16 | 0,0% → 0,0% |
| 50 | 736,22 | 792,67 | +7,67% | 46 → 44 | 56 → 56 | 0,0% → 0,0% |
| 100 | 747,49 | 794,58 | +6,30% | 110 → 100 | 130 → 120 | 0,0% → 0,0% |

### Đánh giá theo mức tải

- **10 người dùng.** Phase 2 xử lý ít hơn 30,59 yêu cầu/giây. p95 tăng 5 ms và p99 tăng 7 ms. Cả thông lượng lẫn độ trễ đều kém hơn Phase 1 ở mức tải nhẹ.
- **50 người dùng.** Phase 2 xử lý thêm 56,45 yêu cầu/giây. p95 giảm 2 ms, còn p99 giữ ở 56 ms. Cải thiện rõ nhất ở mức tải này là thông lượng.
- **100 người dùng.** Phase 2 xử lý thêm 47,09 yêu cầu/giây. Cả p95 và p99 đều giảm 10 ms. Tuy nhiên, trong riêng Phase 2, tăng từ 50 lên 100 người chỉ đem lại thêm 1,91 yêu cầu/giây, trong khi p95 tăng từ 44 lên 100 ms. Đây là dấu hiệu thông lượng bắt đầu chững lại trong kịch bản đã đo.

Locust hiển thị tỉ lệ lỗi **0,0%** ở cả ba mức tải của hai phase. Các chênh lệch trên mô tả kết quả quan sát được. Muốn xác định mức ảnh hưởng riêng của monitoring, cần đo lặp trên cùng máy, cùng commit và cùng dữ liệu ban đầu, với hai chế độ bật và tắt monitoring.

## 3. Kết quả chi tiết của Phase 2

Mỗi dòng là một nhóm yêu cầu trong Locust. Dòng **Tổng** chép từ `Aggregated`, trong đó p95 và p99 tính trên tất cả yêu cầu của lượt chạy. Tên API khôi phục phiên bản bị rút gọn trong ảnh và được ghi đầy đủ theo kịch bản Phase 1.

### Kết quả theo API ở mức 10 người dùng

| API | RPS | p95 (ms) | p99 (ms) | Tỉ lệ lỗi |
|---|---:|---:|---:|---:|
| `GET /api/v1/shares/[token]` | 49,83 | 7 | 9 | 0,0% |
| `POST /api/v1/auth/login` | 0,06 | 285 | 285 | 0,0% |
| `POST /api/v1/diagrams` | 49,88 | 11 | 15 | 0,0% |
| `POST /api/v1/diagrams/[id]/shares` | 49,84 | 12 | 17 | 0,0% |
| `POST /api/v1/diagrams/[id]/versions` | 49,87 | 11 | 15 | 0,0% |
| `POST /api/v1/diagrams/[id]/versions/[version_id]/restore` | 49,86 | 13 | 18 | 0,0% |
| `PUT /api/v1/diagrams/[id]` | 49,87 | 12 | 16 | 0,0% |
| **Tổng** | **299,19** | **12** | **16** | **0,0%** |

### Kết quả theo API ở mức 50 người dùng

| API | RPS | p95 (ms) | p99 (ms) | Tỉ lệ lỗi |
|---|---:|---:|---:|---:|
| `GET /api/v1/shares/[token]` | 131,93 | 40 | 50 | 0,0% |
| `POST /api/v1/auth/login` | 0,28 | 430 | 448 | 0,0% |
| `POST /api/v1/diagrams` | 132,18 | 43 | 55 | 0,0% |
| `POST /api/v1/diagrams/[id]/shares` | 131,99 | 45 | 59 | 0,0% |
| `POST /api/v1/diagrams/[id]/versions` | 132,11 | 42 | 53 | 0,0% |
| `POST /api/v1/diagrams/[id]/versions/[version_id]/restore` | 132,05 | 46 | 59 | 0,0% |
| `PUT /api/v1/diagrams/[id]` | 132,14 | 45 | 58 | 0,0% |
| **Tổng** | **792,67** | **44** | **56** | **0,0%** |

### Kết quả theo API ở mức 100 người dùng

| API | RPS | p95 (ms) | p99 (ms) | Tỉ lệ lỗi |
|---|---:|---:|---:|---:|
| `GET /api/v1/shares/[token]` | 132,07 | 99 | 120 | 0,0% |
| `POST /api/v1/auth/login` | 0,56 | 520 | 536 | 0,0% |
| `POST /api/v1/diagrams` | 132,55 | 100 | 130 | 0,0% |
| `POST /api/v1/diagrams/[id]/shares` | 132,20 | 100 | 130 | 0,0% |
| `POST /api/v1/diagrams/[id]/versions` | 132,39 | 92 | 110 | 0,0% |
| `POST /api/v1/diagrams/[id]/versions/[version_id]/restore` | 132,30 | 100 | 130 | 0,0% |
| `PUT /api/v1/diagrams/[id]` | 132,50 | 100 | 130 | 0,0% |
| **Tổng** | **794,58** | **100** | **120** | **0,0%** |

Ở mức 100 người dùng, đăng nhập có p95 cao nhất (**520 ms**) nhưng chỉ chiếm **0,56 RPS**, do mỗi người dùng ảo chỉ đăng nhập khi khởi tạo. Sáu thao tác nghiệp vụ lặp lại đều đạt khoảng **132 RPS** mỗi thao tác, với p95 từ **92 đến 100 ms**.

## 4. Khả năng đo lường được bổ sung ở Phase 2

| Câu hỏi | Phase 1 | Phase 2 |
|---|---|---|
| Dịch vụ có phản hồi không? | Health check `GET /api/v1/health`. | Health check vẫn phục vụ qua Nginx. Prometheus còn báo `up` cho từng instance, giúp phát hiện Prometheus không thu thập được số liệu từ một backend. |
| API nào chậm? | Locust báo RPS, p95 và p99 theo yêu cầu mà client gửi. | Có thêm histogram thời gian xử lý HTTP theo phương thức và mẫu đường dẫn. Nhóm có thể so sánh p95 hai phía cho cùng thao tác và cửa sổ thời gian. |
| Yêu cầu nào bị lỗi? | Locust đếm yêu cầu thất bại trong kịch bản tải. | Bộ đếm phía server có nhãn mã HTTP. Trong lượt kiểm chứng riêng trên Docker Compose, 12 lần lưu thành công và 4 lần cố ý gửi phiên bản cũ làm hai bộ đếm `200` và `409` tăng tương ứng 12 và 4. |
| Backend có phải chờ kết nối CSDL? | Báo cáo tải ghi nhận tỷ lệ lỗi và độ trễ phía client. | HikariCP cung cấp số kết nối đang dùng (`active`), giới hạn (`max`) và số yêu cầu đang chờ (`pending`) theo từng instance và pool. |

### Những nâng cấp tạo ra khả năng đo mới

1. **Bổ sung Spring Boot Actuator và Micrometer Prometheus Registry.** Actuator cung cấp endpoint xuất số liệu. Micrometer ghi nhận HTTP và HikariCP, gắn nhãn đường dẫn dạng `/api/v1/diagrams/{id}` thay cho ID cụ thể. [Phụ thuộc Maven](../../pom.xml)
2. **Tách cổng quản trị và bật histogram trong profile `monitoring`.** Profile mặc định tắt các endpoint Actuator. Khi bật đo lường, ứng dụng xuất `GET /actuator/prometheus` trên cổng 9091. Spring Security cho phép Prometheus đọc endpoint này. Qua cổng API của Nginx, yêu cầu ẩn danh đến đường dẫn đó trả 401. [Cấu hình mặc định](../../src/main/resources/application.yml) · [Profile monitoring](../../src/main/resources/application-monitoring.yml) · [Quy tắc truy cập](../../src/main/java/com/diagramio/config/SecurityConfig.java)
3. **Thu thập độc lập từ mỗi bản backend.** Prometheus tìm các địa chỉ của service `app` qua DNS Docker và lấy mẫu mỗi 5 giây. Khi tăng từ một lên hai bản backend, phép kiểm tra ghi nhận hai target `UP` và hai chuỗi số liệu pool riêng. Từ thư mục gốc, chạy `docker compose -f docker-compose.yml -f docker-compose.monitoring.yml up -d --build` rồi mở [trang Targets](http://127.0.0.1:9090/targets). [Compose cho monitoring](../../docker-compose.monitoring.yml) · [Cấu hình Prometheus](../../monitoring/prometheus.yml)

Các thay đổi như virtual threads, truy vấn danh sách bỏ cột `data` và chạy nhiều backend sau Nginx đã có ở commit `80b8fd5`, trước khi tích hợp monitoring. [Thay đổi từ mã nguồn Phase 1 đến mốc Compose](https://github.com/24020304-NguyenVanTan/DiagramIO2/compare/9f86c3a...80b8fd5)
