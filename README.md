# DiagramIO pha 1

DiagramIO là backend REST API (JSON) cho một web vẽ sơ đồ UML và ERD trực tuyến: quản lý tài khoản, lưu trữ sơ đồ, lịch sử phiên bản và chia sẻ sơ đồ qua link. Đây là bài tập lớn môn Kiến trúc phần mềm, pha 1. Bản này là baseline, ưu tiên chạy đúng và đơn giản; hiệu năng được đo trên Kaggle CPU để làm mốc so sánh cho pha 2.

## 1. Bài toán và phạm vi

Sinh viên công nghệ thường xuyên vẽ sơ đồ UML và ERD khi làm đồ án. Mỗi bản vẽ có cấu trúc riêng, cần lưu lại lịch sử chỉnh sửa và chia sẻ cho người khác xem hoặc cùng sửa. Hệ thống có hai loại người dùng:

- **Khách (chưa đăng nhập):** xem sơ đồ công khai; xem hoặc sửa sơ đồ qua link chia sẻ, tùy quyền của link.
- **Người dùng đã đăng nhập:** tạo, sửa, xóa sơ đồ của mình; lưu và khôi phục phiên bản; tạo và quản lý link chia sẻ.

Bốn đối tượng chính là User (tài khoản), Diagram (tên, loại UML/ERD, dữ liệu JSON gồm `nodes` và `edges`, trạng thái công khai, chủ sở hữu, `version`), Diagram Version (bản chụp cố định của dữ liệu sơ đồ kèm ghi chú) và Diagram Share (link chia sẻ bằng token với quyền `view` hoặc `edit`).

Pha 1 làm: đăng ký, đăng nhập bằng JWT; quản lý sơ đồ; lịch sử phiên bản và khôi phục; chia sẻ công khai và qua link; chống ghi đè bằng optimistic locking; tài liệu OpenAPI; đóng gói Docker.

Pha 1 không làm: giao diện frontend và canvas; cộng tác thời gian thực (WebSocket, CRDT); đăng nhập qua bên thứ ba; khôi phục mật khẩu qua email; xuất file PNG/SVG/PDF; mẫu sơ đồ.

## 2. Công nghệ

| Thành phần | Lựa chọn |
|---|---|
| Ngôn ngữ, framework | Java 21, Spring Boot 3.4 (Web, Validation, Security) |
| CSDL | PostgreSQL 15, Spring Data JPA, Flyway quản lý schema |
| Xác thực | JWT (jjwt), BCrypt, refresh token lưu dạng SHA-256 |
| Tài liệu API | springdoc-openapi (Swagger UI) |
| Đóng gói | Docker, Docker Compose |
| Kiểm thử | JUnit 5, Mockito, MockMvc, Testcontainers, ArchUnit |

## 3. Kiến trúc

Ứng dụng chia thành ba tầng. Phụ thuộc chỉ đi theo một chiều: tầng API và tầng truy cập dữ liệu đều phụ thuộc vào tầng nghiệp vụ, còn tầng nghiệp vụ không phụ thuộc vào ai.

| Tầng | Package | Vai trò | Được dùng |
|---|---|---|---|
| API | `api` | Controller, DTO, kiểm tra đầu vào, `GlobalExceptionHandler` đổi ngoại lệ nghiệp vụ thành mã HTTP | Spring Web |
| Nghiệp vụ | `domain` | Model, service, interface repository, ngoại lệ nghiệp vụ, luật phân quyền | Chỉ Java thuần |
| Truy cập dữ liệu | `infrastructure` | Entity JPA, Spring Data repository, adapter cài đặt interface của domain, BCrypt, JWT, filter xác thực | Spring Data JPA, Spring Security |
| Lắp ghép | `config` | Tạo service của domain bằng `@Bean`, cấu hình bảo mật và OpenAPI | Spring |

Tầng nghiệp vụ không import Spring, JPA hay Servlet (không có `@Service`, `@Entity`, `@Transactional`). Quy tắc này được `ArchitectureTest` (ArchUnit) kiểm tra mỗi lần chạy test.

Trong mỗi tầng, code được chia theo tính năng:

```
src/main/java/com/diagramio/
├── api/             auth, user, diagram, version, share (mỗi phần có controller và dto/), dto/ dùng chung
├── domain/          auth, user, diagram, version, share, access (Caller, ShareRole), exception
├── infrastructure/  auth, user, diagram, version, share (entity, JpaRepository, RepositoryAdapter), security
└── config/          AuthConfig, DiagramConfig, DiagramVersionConfig, ShareConfig, SecurityConfig, OpenApiConfig
src/main/resources/db/migration/   V1__create_tables.sql, V2__seed_sample_user.sql, V3__create_refresh_tokens.sql
```

Một số điểm thiết kế chính:

- Xác thực nằm trong hai filter thay vì lặp lại ở từng endpoint. Filter JWT đọc `Authorization: Bearer <token>`, filter thứ hai đọc `X-Share-Token` của link chia sẻ. Hai filter không tự chặn request; việc trả 401 do `SecurityConfig` quyết định.
- Thông tin người gọi được gom vào `Caller` (người dùng đăng nhập và/hoặc link chia sẻ). Mọi luật quyền nằm trong `Caller` với bốn hàm `canView`, `canViewHistory`, `canEdit`, `canManage`, nên service không cần biết người gọi đến bằng cách nào. Controller không tự đọc thông tin xác thực mà nhận sẵn tham số `Caller` (khách nếu không đăng nhập, không có link) hoặc `@CurrentUser UUID` (endpoint cần tài khoản, thiếu thì 401).
- Transaction được truyền vào domain qua interface `TransactionRunner`; tầng infrastructure cài đặt bằng `TransactionTemplate`. Nhờ vậy service vẫn là Java thuần mà vẫn bọc được nhiều bước trong một transaction (làm mới token, lưu và khôi phục phiên bản). Khi nào cần transaction được ghi thành quy tắc trong `AGENTS.md`.
- Quyền trên sơ đồ được kiểm tra ở một chỗ: `DiagramAccess.require(id, caller, Permission)` trả 404, 401 hoặc 403 thống nhất cho mọi module.
- Dữ liệu sơ đồ là kiểu `DiagramData` (kiểm tra cấu trúc và 2 MB khi tạo từ request), loại sơ đồ là enum `DiagramType`. `Diagram` tách metadata (`updateMetadata`) khỏi nội dung (`replaceContent`); mọi thay đổi nội dung, kể cả khôi phục phiên bản, đi qua `replaceContent`. Đây là chỗ nối cho pha 2 (sửa theo thao tác, sự kiện, cache).
- Chống ghi đè khi nhiều người cùng sửa bằng optimistic locking (`@Version`). Lưu và khôi phục phiên bản khóa dòng sơ đồ (`SELECT ... FOR UPDATE`) để các yêu cầu đồng thời xếp hàng.
- Schema CSDL do Flyway quản lý, Hibernate chỉ kiểm tra schema khớp với entity (`ddl-auto: validate`). CSDL gồm năm bảng: `users`, `refresh_tokens`, `diagrams`, `diagram_versions`, `diagram_shares`.

## 4. Đặc tả API

Mọi endpoint có tiền tố `/api/v1`. Đặc tả đầy đủ (request, response, mã lỗi) nằm trong [docs/openapi.yaml](docs/openapi.yaml); khi app đang chạy có thể xem và gọi thử trên Swagger UI tại `http://localhost:8080/swagger-ui.html`. Các luồng xử lý phức tạp được vẽ trong [docs/luong-nghiep-vu.md](docs/luong-nghiep-vu.md).

| Nhóm | Method | Endpoint | Mô tả | Quyền |
|---|---|---|---|---|
| Xác thực | POST | `/auth/register` | Đăng ký tài khoản | Công khai |
| | POST | `/auth/login` | Đăng nhập, nhận access token và refresh token | Công khai |
| | POST | `/auth/refresh-token` | Đổi refresh token lấy cặp token mới | Công khai |
| | POST | `/auth/logout` | Thu hồi refresh token | Đăng nhập |
| | GET | `/users/me` | Thông tin cá nhân | Đăng nhập |
| | PATCH | `/users/me/password` | Đổi mật khẩu, cần mật khẩu cũ | Đăng nhập |
| Sơ đồ | GET | `/diagrams` | Sơ đồ của tôi: lọc theo loại, tìm theo tên, phân trang | Đăng nhập |
| | POST | `/diagrams` | Tạo sơ đồ mới | Đăng nhập |
| | GET | `/diagrams/public` | Danh sách sơ đồ công khai | Công khai |
| | GET | `/diagrams/{id}` | Chi tiết sơ đồ kèm dữ liệu | Sơ đồ công khai, chủ, hoặc có link |
| | PUT | `/diagrams/{id}` | Cập nhật sơ đồ, kèm `version` | Chủ hoặc link edit |
| | PATCH | `/diagrams/{id}` | Cập nhật một phần sơ đồ bằng JSON Patch (RFC 6902), kèm `version` | Chủ hoặc link edit |
| | DELETE | `/diagrams/{id}` | Xóa sơ đồ | Chủ |
| Phiên bản | GET | `/diagrams/{id}/versions` | Danh sách phiên bản, mới nhất trước | Chủ hoặc có link |
| | POST | `/diagrams/{id}/versions` | Lưu phiên bản mới kèm ghi chú | Chủ hoặc link edit |
| | GET | `/diagrams/{id}/versions/{version_id}` | Chi tiết một phiên bản | Chủ hoặc có link |
| | POST | `/diagrams/{id}/versions/{version_id}/restore` | Khôi phục về phiên bản đã chọn | Chủ hoặc link edit |
| Chia sẻ | GET | `/diagrams/{id}/shares` | Danh sách link chia sẻ | Chủ |
| | POST | `/diagrams/{id}/shares` | Tạo link quyền `view` hoặc `edit` | Chủ |
| | PATCH | `/diagrams/{id}/shares/{share_id}` | Đổi quyền của link | Chủ |
| | DELETE | `/diagrams/{id}/shares/{share_id}` | Thu hồi link | Chủ |
| | GET | `/shares/{token}` | Mở link chia sẻ: trả sơ đồ và quyền | Công khai |
| Hệ thống | GET | `/health` | Trạng thái dịch vụ và kết nối CSDL | Công khai |

Có hai cách xác thực. Người dùng đăng nhập gửi `Authorization: Bearer <accessToken>`. Người cầm link chia sẻ gửi `X-Share-Token: <shareToken>` khi gọi các endpoint `/diagrams/{id}...`, không cần đăng nhập. Gửi cả hai thì được gộp quyền.

Các quy tắc nghiệp vụ chính:

- Mật khẩu băm bằng BCrypt. Access token có hạn 15 phút. Refresh token có hạn 7 ngày, chỉ dùng được một lần và DB chỉ lưu bản băm. Sai email hay sai mật khẩu đều trả cùng một thông báo.
- Sơ đồ mới luôn ở chế độ riêng tư, dữ liệu khởi tạo là `{"nodes": [], "edges": []}`, loại chỉ nhận `UML` hoặc `ERD`.
- Khi cập nhật, client gửi `version` đang thấy. Lệch với CSDL thì trả 409 và dữ liệu giữ nguyên; khớp thì `version` tăng thêm 1. Trường `data` phải là object có mảng `nodes` và `edges`, tối đa 2 MB. Chỉ chủ được đổi `isPublic`.
- Phiên bản đã lưu không sửa được. Khi khôi phục, hệ thống tự lưu một phiên bản sao lưu trạng thái hiện tại rồi mới chép dữ liệu cũ vào, cả hai bước trong một transaction.
- Chỉ chủ quản lý được link chia sẻ. Link `view` cho xem sơ đồ và lịch sử; link `edit` cho sửa thêm sơ đồ, lưu và khôi phục phiên bản. Link bị thu hồi thì mất hiệu lực ngay, mở lại nhận 404.

Mọi lỗi trả cùng một khung JSON:

```json
{ "timestamp": "2026-10-28T07:30:00Z", "status": 409, "error": "Conflict",
  "message": "Diagram version conflict: requested 1, current 2", "path": "/api/v1/diagrams/..." }
```

| Mã | Khi nào |
|---|---|
| 400 | Thiếu trường, sai định dạng, `title` dài hơn 255 ký tự, `data` sai cấu trúc hoặc quá 2 MB, `size` lớn hơn 100, mật khẩu cũ sai |
| 401 | Chưa xác thực, token sai hoặc hết hạn, sai email hoặc mật khẩu; chỉ cầm `X-Share-Token` khi gọi endpoint cần tài khoản (`/users/me`, đăng xuất, sơ đồ của tôi, quản lý link); bị từ chối trên một sơ đồ khi không có tài khoản lẫn link của sơ đồ đó (ví dụ khách mở sơ đồ riêng tư) |
| 403 | Đã biết người gọi (có tài khoản, hoặc có link của chính sơ đồ đó) nhưng không đủ quyền với sơ đồ |
| 404 | Không tìm thấy sơ đồ, phiên bản, link, đường dẫn; token chia sẻ đã bị thu hồi |
| 405 | Sai method HTTP (header `Allow` liệt kê method hợp lệ) |
| 409 | Lệch `version` khi cập nhật hoặc lưu phiên bản; email hay username đã tồn tại |
| 415 | Sai `Content-Type` (API nhận `application/json`) |
| 503 | `/health` khi mất kết nối CSDL |

## 5. Cách chạy

Chỉ cần Docker để chạy toàn bộ hệ thống. Muốn chạy app từ IDE hoặc chạy test thì cần thêm JDK 21.

Chạy toàn bộ bằng Docker:

```bash
cp .env.example .env            # đổi mật khẩu, JWT_SECRET, cổng nếu cần
docker compose up -d --build    # build image app, chạy PostgreSQL và app
```

App chạy ở `http://localhost:8080` (đổi bằng `APP_PORT`). Flyway tự tạo bảng và tài khoản mẫu `uet@gmail.com` / `uet123456` ở lần chạy đầu. Container app có healthcheck gọi `/api/v1/health`.

Chạy app từ IDE khi đang phát triển: chạy riêng CSDL bằng `docker compose up -d postgres`, rồi chạy `DiagramioApplication` (hoặc `./mvnw spring-boot:run`). App tự đọc file `.env`, nên `SPRING_DATASOURCE_URL` phải trỏ đúng cổng `POSTGRES_PORT`. Hai cách chạy dùng chung cổng 8080, không chạy cùng lúc.

| Biến trong `.env` | Ý nghĩa |
|---|---|
| `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB` | Tài khoản và tên CSDL; mật khẩu chỉ có tác dụng ở lần đầu tạo volume |
| `POSTGRES_PORT`, `APP_PORT` | Cổng mở ra máy cho CSDL và app |
| `SPRING_DATASOURCE_*` | Kết nối CSDL khi chạy app từ IDE |
| `JWT_SECRET` | Khóa ký JWT, ít nhất 32 ký tự; bắt buộc đổi khi triển khai thật |

Thử nhanh bằng `curl`:

```bash
TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H "Content-Type: application/json" \
  -d '{"email":"uet@gmail.com","password":"uet123456"}' | jq -r .accessToken)
curl -s -X POST localhost:8080/api/v1/diagrams -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"title":"Shop ERD","diagramType":"ERD"}'
```

Một số việc thường làm khác:

- Chạy test: `./mvnw test` (cần Docker đang chạy). Có ba nhóm test:
  - Unit test và test controller (MockMvc): chạy được ở mọi máy.
  - Test CSDL trong `infrastructure` (Testcontainers): không có Docker thì tự bỏ qua.
  - Test E2E hộp đen trong `src/test/java/com/diagramio/e2e`: khởi động cả app trên cổng ngẫu nhiên với PostgreSQL thật và chỉ gọi API qua HTTP, kiểm tra mọi endpoint với từng vai trò (chủ, link edit, link view, người khác, khách). Nhóm này cố ý báo lỗi khi không có Docker để không "xanh giả". Chạy riêng: `./mvnw test -Dtest='com.diagramio.e2e.**'`; bỏ qua: `./mvnw test -Dtest='!com.diagramio.e2e.**'`.
  - Dùng JDK mới hơn 21 (ví dụ 25) thì thêm `-DargLine="-Dnet.bytebuddy.experimental=true"` để Mockito chạy được.
- Xuất lại đặc tả API sau khi đổi endpoint (app đang chạy): `curl -o docs/openapi.yaml http://localhost:8080/v3/api-docs.yaml`. Khóa được sắp xếp cố định và server là URL tương đối, nên file chỉ thay đổi khi API thay đổi; diff khác rỗng nghĩa là phải commit lại file này.
- Thay đổi CSDL: thêm file migration mới dạng `V<số>__mo_ta.sql` (hai dấu gạch dưới) trong `src/main/resources/db/migration`, không sửa các file đã có.

## 6. Kiểm thử tải trên Kaggle

Link notebook: [https://www.kaggle.com/code/minhwayne/diagramio]

Toàn bộ hệ thống gồm ứng dụng Spring Boot (Java 21), CSDL PostgreSQL 16 và công cụ Locust (headless) được khởi chạy trực tiếp trên cùng một Kaggle Notebook (`localhost:8080`). Việc kiểm thử trên `localhost` giúp loại bỏ hoàn toàn độ trễ đường truyền Internet và đo lường chính xác hiệu năng thực tế của Backend. Kết quả dưới đây là mốc baseline; pha 2 cần chạy lại cùng cấu hình và kịch bản để so sánh.

| Thông số | Giá trị |
|---|---|
| Máy | Kaggle Notebook CPU: 4 vCPU, 31 GB RAM |
| Phần mềm | Java 21, PostgreSQL 16, Locust (Python 3.13) |
| Mã nguồn được đo | commit cuối cùng|
| Dữ liệu ban đầu | Pre-seed sẵn 100 tài khoản cố định vào CSDL trước khi đo |
| Kịch bản | Mỗi Virtual User đăng nhập 1 lần duy nhất lúc khởi tạo (`on_start`), sau đó chạy lặp liên tục chuỗi 5 bước nghiệp vụ (Tạo sơ đồ → Sửa & Snapshot → Khôi phục → Tạo link chia sẻ → Truy cập link chia sẻ) cho đến hết thời gian đo. |

### Cách chạy trên Kaggle Notebook:
1. Cài đặt JDK 21, PostgreSQL 16 và Locust (`pip install locust`).
2. Chuyển cơ chế xác thực PostgreSQL sang `trust` cho `localhost` và tạo database `diagramio`.
3. Clone repository, build ứng dụng bằng `./mvnw clean package -DskipTests` và chạy `java -jar target/diagramio-0.0.1-SNAPSHOT.jar &` (Flyway tự động tạo bảng).
4. Khởi tạo dữ liệu mẫu (Pre-seed 100 users) và thực thi script Locust đo tải ở các mức 10, 50, 100 users.

---

### Kết quả kiểm thử chi tiết theo từng mức tải

#### Mức tải 10 Users (Tải nhẹ)
* **Tổng RPS:** 286.18 requests/s | **Tổng Tỉ lệ lỗi:** 0.0% | **p95 Tổng:** 14 ms | **p99 Tổng:** 17 ms

| Phương thức & Endpoint | RPS | p95 (ms) | p99 (ms) | Tỉ lệ lỗi |
|---|---|---|---|---|
| POST /api/v1/auth/login *(on_start)* | 0.06 | 470 | 470 | 0.0% |
| POST /api/v1/diagrams | 47.70 | 13 | 15 | 0.0% |
| PUT /api/v1/diagrams/[id] | 47.70 | 14 | 17 | 0.0% |
| POST /api/v1/diagrams/[id]/versions | 47.70 | 14 | 16 | 0.0% |
| POST /api/v1/diagrams/[id]/versions/[version_id]/restore | 47.78 | 15 | 18 | 0.0% |
| POST /api/v1/diagrams/[id]/shares | 47.68 | 14 | 17 | 0.0% |
| GET /api/v1/shares/[token] | 47.66 | 8 | 9 | 0.0% |

---

#### Mức tải 50 Users (Tải trung bình)
* **Tổng RPS:** 583.59 requests/s | **Tổng Tỉ lệ lỗi:** 0.0% | **p95 Tổng:** 63 ms | **p99 Tổng:** 79 ms

| Phương thức & Endpoint | RPS | p95 (ms) | p99 (ms) | Tỉ lệ lỗi |
|---|---|---|---|---|
| POST /api/v1/auth/login *(on_start)* | 0.28 | 680 | 700 | 0.0% |
| POST /api/v1/diagrams | 97.34 | 63 | 79 | 0.0% |
| PUT /api/v1/diagrams/[id] | 97.28 | 64 | 82 | 0.0% |
| POST /api/v1/diagrams/[id]/versions | 97.25 | 56 | 72 | 0.0% |
| POST /api/v1/diagrams/[id]/versions/[version_id]/restore | 97.20 | 64 | 82 | 0.0% |
| POST /api/v1/diagrams/[id]/shares | 97.14 | 64 | 80 | 0.0% |
| GET /api/v1/shares/[token] | 97.11 | 61 | 72 | 0.0% |

---

#### Mức tải 100 Users (Tải cao)
* **Tổng RPS:** 598.01 requests/s | **Tổng Tỉ lệ lỗi:** 0.0% | **p95 Tổng:** 140 ms | **p99 Tổng:** 170 ms

| Phương thức & Endpoint | RPS | p95 (ms) | p99 (ms) | Tỉ lệ lỗi |
|---|---|---|---|---|
| POST /api/v1/auth/login *(on_start)* | 0.56 | 810 | 920 | 0.0% |
| POST /api/v1/diagrams | 99.85 | 140 | 170 | 0.0% |
| PUT /api/v1/diagrams/[id] | 99.69 | 150 | 170 | 0.0% |
| POST /api/v1/diagrams/[id]/versions | 99.60 | 130 | 150 | 0.0% |
| POST /api/v1/diagrams/[id]/versions/[version_id]/restore | 99.50 | 150 | 170 | 0.0% |
| POST /api/v1/diagrams/[id]/shares | 99.44 | 140 | 160 | 0.0% |
| GET /api/v1/shares/[token] | 99.37 | 140 | 160 | 0.0% |

---

### Nhận xét & Đánh giá hiệu năng Baseline
1. **Thông lượng tối đa (Maximum Throughput):** Sau khi giải phóng được điểm nghẽn BCrypt login lặp lại, thông lượng hệ thống đạt mốc ngưỡng giới hạn ~600 RPS trên cấu hình 4 vCPU của Kaggle.
2. **Độ trễ:** 
   * Ở mức 10 users: Độ trễ phản hồi thấp, p95 chỉ từ 14ms – 18ms.
   * Ở mức 50 users: Độ trễ giữ ổn định ở mốc 60ms – 80ms.
   * Ở mức 100 users: Tổng RPS bắt đầu chạm trần bão hòa (~600 req/s), độ trễ p95 tăng lên 140ms – 170ms nhưng hệ thống vẫn phản hồi dưới 0.15s.
3. **Độ tin cậy:** Tỉ lệ lỗi ghi nhận 0.0% trên toàn bộ 3 mức tải, khẳng định tính toàn vẹn dữ liệu và khả năng quản lý connection pool của Spring Boot + PostgreSQL vận hành rất chính xác.

## 7. Hướng cải tiến cho pha 2

Baseline cố ý chưa tối ưu. Các hướng dưới đây đều đo được trước và sau bằng cùng kịch bản ở mục 6.

| Thuộc tính | Hiện trạng | Hướng cải tiến |
|---|---|---|
| Hiệu năng truy vấn | Chỉ có index trên `diagrams.owner_id`. Tìm theo tên dùng `LIKE '%...%'` nên phải quét toàn bộ sơ đồ của người dùng | Thêm index cho `diagram_shares.diagram_id` và `diagrams.is_public`; dùng `pg_trgm` cho tìm kiếm theo tên |
| Hiệu năng danh sách | API danh sách không trả `data` nhưng vẫn đọc cả cột này (tới 2 MB mỗi sơ đồ). Mỗi lần lấy danh sách có thể chạy tới 4 câu lệnh (hai lần SELECT, hai lần COUNT) | Chỉ đọc các cột cần thiết; gộp phần đếm vào một câu lệnh hoặc chuyển sang phân trang theo con trỏ, kèm sắp xếp theo `updated_at` |
| Hiệu năng đọc | Mọi lần xem sơ đồ và mọi request có `X-Share-Token` đều truy vấn CSDL | Cache sơ đồ hay được đọc và kết quả tra token (Caffeine khi chạy một bản, Redis khi chạy nhiều bản), xóa cache khi sơ đồ được sửa hoặc link bị thu hồi |
| Dung lượng dữ liệu | Mỗi lần sửa gửi lại toàn bộ `data`; mỗi phiên bản lưu nguyên một bản sao `data` | **Đã triển khai một phần:** Thêm `PATCH /api/v1/diagrams/{id}` hỗ trợ JSON Patch (RFC 6902) để chỉ gửi phần thay đổi trên `data` (giữ nguyên `PUT`, không bật nén gzip) |
| Khả năng mở rộng | Chạy một bản app. App không giữ trạng thái phiên (JWT), khóa và `version` nằm trong CSDL | Chạy nhiều bản app sau load balancer (ví dụ `docker compose up --scale app=3` cùng nginx); khi CSDL thành nút thắt thì thêm bản sao chỉ đọc và chỉnh pool kết nối |
| Cộng tác thời gian thực | Hai người cùng sửa thì người lưu sau nhận 409 và phải tải lại sơ đồ | **Đã triển khai (chuyển từ pha 2 sang):** WebSocket `/api/v1/ws/diagrams/{diagramId}` chuyển tiếp và lưu gói tin CRDT nhị phân (Yjs/Automerge) qua khung binary (`0x00` CRDT update, `0x01` awareness), cấp danh tính khách/người dùng (`WELCOME`, `PARTICIPANT_JOINED`, `PARTICIPANT_LEFT`), dùng `InMemoryCollaborationBroker` (không dùng Redis) |
| Bảo mật | Không giới hạn số lần đăng nhập sai; link chia sẻ không có hạn dùng; chưa cấu hình CORS nên frontend ở domain khác chưa gọi được API | **Đã triển khai (chuyển từ pha 2 sang):** Giới hạn tần suất đăng nhập sai (`429 Too Many Requests` + `Retry-After`); phát hiện refresh token bị dùng lại qua `family_id` để thu hồi toàn bộ chuỗi token; hỗ trợ thời hạn `expiresAt` tùy chọn cho link chia sẻ (tự vô hiệu khi hết hạn); cấu hình CORS chỉ cho phép whitelist origin trong `CORS_ALLOWED_ORIGINS` |
| Đo lường | Chỉ có `/health` | Thêm Spring Boot Actuator và Prometheus để theo dõi thời gian xử lý, pool kết nối, tỉ lệ lỗi trong lúc kiểm thử tải |

## 8. Tài liệu liên quan

- [Báo cáo so sánh đo lường Phase 1 và hiện tại](docs/monitoring/README.md) trình bày những nâng cấp, kết quả kiểm thử tải và ví dụ phân tích độ trễ.
- [docs/openapi.yaml](docs/openapi.yaml): đặc tả API dạng OpenAPI 3.1. Xem trực quan bằng cách mở file trong [Swagger Editor](https://editor.swagger.io) (File, Import file) hoặc extension OpenAPI của VS Code.
- [docs/luong-nghiep-vu.md](docs/luong-nghiep-vu.md): flowchart các luồng xác thực, phân quyền, cập nhật sơ đồ, phiên bản và chia sẻ.
# DiagramIO pha 2
## 1. Cải tiến kiến trúc
- Sử dụng java vThread để tăng hiệu năng truy vấn
- Bỏ cột 'data' ra khỏi truy vấn danh sách, tối ưu số truy vấn cho API GET
- Scale trên docker tùy ý và trong môi trường Kaggle 2 instance cùng ngnix load balancer(4 vCPU là bottleneck, chưa kể phải chạy cùng ngnix và PostgreSQL). Tuy nhiên kaggle bị bottleneck CPU, hiệu năng giảm khi scale nên cuối cùng ko áp dụng, chỉ dùng trên Docker
- Thêm API patch, dùng json patch chỉ gửi 1 phần đã sửa về. Vì gói tin nhỏ, việc nén bằng gzip không có ý nghĩa mà còn tăng tải CPU, quyết định không cài đặt.
- WebSocket `/api/v1/ws/diagrams/{diagramId}` chuyển tiếp và lưu gói tin CRDT nhị phân (Yjs/Automerge) qua khung binary (`0x00` CRDT update, `0x01` awareness), cấp danh tính khách/người dùng (`WELCOME`, `PARTICIPANT_JOINED`
- Giới hạn tần suất đăng nhập sai (`429 Too Many Requests` + `Retry-After`); phát hiện refresh token bị dùng lại qua `family_id` để thu hồi toàn bộ chuỗi token; hỗ trợ thời hạn `expiresAt` tùy chọn cho link chia sẻ (tự vô hiệu khi hết hạn); cấu hình CORS chỉ cho phép whitelist origin trong `CORS_ALLOWED_ORIGINS`
- Thêm Spring Boot Actuator và Prometheus để theo dõi thời gian xử lý, pool kết nối, tỉ lệ lỗi trong lúc kiểm thử tải
- Theo như gợi ý hướng cải tiến của nhóm pha 1 đã thử nghiệm nhưng kịch bản kiểm thử nặng về ghi, thêm index làm giảm 1% RPS, Caffeine giảm RPS ~2% và làm mất tính đúng đắn khi scale app, Redis làm giảm 15% RPS và đặc biệt khi scale 2 instances làm mất 25% RPS do CPU bottleneck. Quyết định không cài đặt
## 6. Kiểm thử tải trên Kaggle
Link notebook: [https://www.kaggle.com/code/ngvntan/diagramio2]

Toàn bộ hệ thống gồm ứng dụng Spring Boot (Java 21), CSDL PostgreSQL 16 và công cụ Locust (headless) được khởi chạy trực tiếp trên cùng một Kaggle Notebook (`localhost:8080`). Việc kiểm thử trên `localhost` giúp loại bỏ hoàn toàn độ trễ đường truyền Internet và đo lường chính xác hiệu năng thực tế của Backend. Kết quả dưới đây là mốc baseline; pha 2 cần chạy lại cùng cấu hình và kịch bản để so sánh.

| Thông số | Giá trị |
|---|---|
| Máy | Kaggle Notebook CPU: 4 vCPU, 31 GB RAM |
| Phần mềm | Java 21, PostgreSQL 16, Locust (Python 3.13) |
| Mã nguồn được đo | commit bcc0d20, nay laf branch kaggle-rps-test|
| Dữ liệu ban đầu | Pre-seed sẵn 100 tài khoản cố định vào CSDL trước khi đo |
| Kịch bản | Mỗi Virtual User đăng nhập 1 lần duy nhất lúc khởi tạo (`on_start`), sau đó chạy lặp liên tục chuỗi 5 bước nghiệp vụ (Tạo sơ đồ → Sửa & Snapshot → Khôi phục → Tạo link chia sẻ → Truy cập link chia sẻ) cho đến hết thời gian đo. |

### Cách chạy trên Kaggle Notebook:
1. Cài đặt JDK 21, PostgreSQL 16 và Locust (`pip install locust`).
2. Chuyển cơ chế xác thực PostgreSQL sang `trust` cho `localhost` và tạo database `diagramio`.
3. Clone repository, build ứng dụng bằng `./mvnw clean package -DskipTests` và chạy `java -jar target/diagramio-0.0.1-SNAPSHOT.jar &` (Flyway tự động tạo bảng).
4. Khởi tạo dữ liệu mẫu (Pre-seed 100 users) và thực thi script Locust đo tải ở các mức 10, 50, 100 users.

---

### Kết quả kiểm thử chi tiết theo từng mức tải

#### Mức tải 10 Users (Tải nhẹ)
* **Tổng RPS:** 312.83 requests/s | **Tổng Tỉ lệ lỗi:** 0.0% | **p95 Tổng:** 9 ms | **p99 Tổng:** 12 ms

| Phương thức & Endpoint | RPS | p95 (ms) | p99 (ms) | Tỉ lệ lỗi |
|---|---|---|---|---|
| POST /api/v1/auth/login *(on_start)* | 0.06 | 425 | 425 | 0.0% |
| POST /api/v1/diagrams | 52.16 | 8 | 10 | 0.0% |
| PUT /api/v1/diagrams/[id] | 52.14 | 9 | 13 | 0.0% |
| POST /api/v1/diagrams/[id]/versions | 52.14 | 9 | 11 | 0.0% |
| POST /api/v1/diagrams/[id]/versions/[version_id]/restore | 52.12 | 11 | 13 | 0.0% |
| POST /api/v1/diagrams/[id]/shares | 52.11 | 10 | 12 | 0.0% |
| GET /api/v1/shares/[token] | 52.11 | 4 | 5 | 0.0% |

---

#### Mức tải 50 Users (Tải trung bình)
* **Tổng RPS:** 1119.40 requests/s | **Tổng Tỉ lệ lỗi:** 0.0% | **p95 Tổng:** 29 ms | **p99 Tổng:** 42 ms

| Phương thức & Endpoint | RPS | p95 (ms) | p99 (ms) | Tỉ lệ lỗi |
|---|---|---|---|---|
| POST /api/v1/auth/login *(on_start)* | 0.28 | 500 | 537 | 0.0% |
| POST /api/v1/diagrams | 186.65 | 25 | 36 | 0.0% |
| PUT /api/v1/diagrams/[id] | 186.58 | 30 | 42 | 0.0% |
| POST /api/v1/diagrams/[id]/versions | 186.56 | 28 | 39 | 0.0% |
| POST /api/v1/diagrams/[id]/versions/[version_id]/restore | 186.51 | 31 | 43 | 0.0% |
| POST /api/v1/diagrams/[id]/shares | 186.43 | 33 | 48 | 0.0% |
| GET /api/v1/shares/[token] | 186.39 | 23 | 35 | 0.0% |

---

#### Mức tải 100 Users (Tải cao)
* **Tổng RPS:** 1146.67 requests/s | **Tổng Tỉ lệ lỗi:** 0.0% | **p95 Tổng:** 120 ms | **p99 Tổng:** 180 ms

| Phương thức & Endpoint | RPS | p95 (ms) | p99 (ms) | Tỉ lệ lỗi |
|---|---|---|---|---|
| POST /api/v1/auth/login *(on_start)* | 0.56 | 490 | 570 | 0.0% |
| POST /api/v1/diagrams | 192.21 | 140 | 170 | 0.0% |
| PUT /api/v1/diagrams/[id] | 191.15 | 120 | 180 | 0.0% |
| POST /api/v1/diagrams/[id]/versions | 191.09 | 100 | 150 | 0.0% |
| POST /api/v1/diagrams/[id]/versions/[version_id]/restore | 190.99 | 110 | 160 | 0.0% |
| POST /api/v1/diagrams/[id]/shares | 190.90 | 150 | 210 | 0.0% |
| GET /api/v1/shares/[token] | 190.79 | 120 | 170 | 0.0% |

---

### Nhận xét & Đánh giá hiệu năng Baseline
1. **Thông lượng tối đa (Maximum Throughput):** Sau khi chỉnh sửa pha 2 và giảm tải locust, thông lượng hệ thống đạt mốc ngưỡng giới hạn ~1150 RPS trên cấu hình 4 vCPU của Kaggle.
2. **Độ trễ:** 
   * Ở mức 10 users: Độ trễ phản hồi thấp, p95 chỉ từ 10ms – 13ms.
   * Ở mức 50 users: Độ trễ giữ ổn định ở mốc 30ms – 40ms.
   * Ở mức 100 users: Tổng RPS bắt đầu chạm trần bão hòa (~1150 req/s), độ trễ p95 tăng lên 100ms – 160ms nhưng hệ thống vẫn phản hồi dưới 0.15s.
3. **Độ tin cậy:** Tỉ lệ lỗi ghi nhận 0.0% trên toàn bộ 3 mức tải, khẳng định tính toàn vẹn dữ liệu và khả năng quản lý connection pool của Spring Boot + PostgreSQL vận hành rất chính xác.

