package com.diagramio.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * E2E kiểm thử 4 cải tiến bảo mật pha 2:
 * 1) Giới hạn tần suất đăng nhập sai (429 + Retry-After).
 * 2) Phát hiện tái sử dụng refresh token để thu hồi toàn bộ chuỗi token (family_id).
 * 3) Thời hạn hết hạn tùy chọn (expiresAt) cho link chia sẻ.
 * 4) Cấu hình CORS chỉ cho phép origin của frontend trong whitelist.
 */
class SecurityImprovementsE2eTest extends E2eTestBase {

    @Test
    void loginRateLimitBlocksAfterFiveFailedAttemptsAndLeavesOtherUsersUnaffected() {
        Actor victim = registerAndLogin();
        Actor other = registerAndLogin();

        for (int i = 0; i < 5; i++) {
            Res fail = login(victim.email(), "WrongPassword!999");
            assertError(fail, 401);
        }

        // Lần thứ 6 bị chặn với 429 + header Retry-After (kể cả khi gửi mật khẩu đúng)
        Res blocked = login(victim.email(), PASSWORD);
        assertError(blocked, 429);
        assertThat(blocked.header("Retry-After")).isNotBlank();
        assertThat(Long.parseLong(blocked.header("Retry-After"))).isGreaterThan(0);

        // Người dùng khác vẫn đăng nhập bình thường
        Res otherLogin = login(other.email(), PASSWORD);
        assertStatus(otherLogin, 200);
    }

    @Test
    void refreshTokenReuseDetectionRevokesEntireTokenFamily() {
        Actor user = registerAndLogin();
        String r1 = user.refreshToken();

        // Lần 1: đổi R1 lấy R2 (R1 bị thu hồi, R2 cùng family_id đang hoạt động)
        Res rotate1 = post(API + "/auth/refresh-token").json(obj("refreshToken", r1)).send();
        assertStatus(rotate1, 200);
        String r2 = rotate1.json().path("refreshToken").asText();
        assertThat(r2).isNotBlank().isNotEqualTo(r1);

        // Kẻ tấn công dùng lại R1 đã thu hồi -> 401 và thu hồi luôn cả chuỗi (bao gồm R2)
        Res replay = post(API + "/auth/refresh-token").json(obj("refreshToken", r1)).send();
        assertError(replay, 401);

        // R2 hợp lệ trước đó nay cũng bị vô hiệu ngay lập tức -> 401
        Res useR2AfterReuse = post(API + "/auth/refresh-token").json(obj("refreshToken", r2)).send();
        assertError(useR2AfterReuse, 401);
    }

    @Test
    void shareLinkExpirationRejectsPastDateAndInvalidatesTokenAfterExpiry() throws Exception {
        Actor owner = registerAndLogin();
        String diagramId = createDiagramId(owner);

        // Tạo link với expiresAt trong quá khứ -> 400
        Res pastShare = post(API + "/diagrams/" + diagramId + "/shares")
                .as(owner)
                .json(obj("role", "view", "expiresAt", Instant.now().minusSeconds(60).toString()))
                .send();
        assertError(pastShare, 400);

        // Tạo link hết hạn sau 2 giây -> 201 và truy cập được ngay lập tức
        Instant expiresAt = Instant.now().plusSeconds(2);
        Res created = post(API + "/diagrams/" + diagramId + "/shares")
                .as(owner)
                .json(obj("role", "view", "expiresAt", expiresAt.toString()))
                .send();
        assertStatus(created, 201);
        JsonNode shareJson = created.json();
        String token = shareJson.path("shareToken").asText();
        assertThat(shareJson.path("expiresAt").asText()).isNotBlank();

        // Trước khi hết hạn: mở link công khai & X-Share-Token đều 200
        assertStatus(get(API + "/shares/" + token).send(), 200);
        assertStatus(get(API + "/diagrams/" + diagramId).share(token).send(), 200);

        // Chờ qua thời điểm hết hạn
        Thread.sleep(2500);

        // Sau khi hết hạn: GET /shares/{token} trả 404, X-Share-Token không còn quyền -> 401
        assertError(get(API + "/shares/" + token).send(), 404);
        assertError(get(API + "/diagrams/" + diagramId).share(token).send(), 401);
    }

    @Test
    void corsAllowsConfiguredFrontendOriginAndRejectsUnknownOrigin() {
        // Preflight từ origin nằm trong whitelist (http://localhost:3000) -> 200 kèm CORS headers
        Res allowedPreflight = method("OPTIONS", API + "/diagrams")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "Authorization, Content-Type")
                .send();
        assertStatus(allowedPreflight, 200);
        assertThat(allowedPreflight.header("Access-Control-Allow-Origin")).isEqualTo("http://localhost:3000");
        assertThat(allowedPreflight.header("Access-Control-Allow-Credentials")).isEqualTo("true");

        // Preflight từ domain lạ -> bị từ chối 403 và không có Access-Control-Allow-Origin
        Res deniedPreflight = method("OPTIONS", API + "/diagrams")
                .header("Origin", "https://evil.example.com")
                .header("Access-Control-Request-Method", "POST")
                .send();
        assertStatus(deniedPreflight, 403);
        assertThat(deniedPreflight.header("Access-Control-Allow-Origin")).isNull();
    }
}

