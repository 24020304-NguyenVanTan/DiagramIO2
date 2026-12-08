package com.diagramio.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@ActiveProfiles("monitoring")
@AutoConfigureObservability
@TestPropertySource(properties = "management.server.port=0")
class MonitoringE2eTest extends E2eTestBase {

    @LocalManagementPort
    private int managementPort;

    @Test
    void exportsHttpHistogramAndPoolMetricsOnManagementPort() {
        Actor user = registerAndLogin();
        assertStatus(get(API + "/health").send(), 200);

        String endpoint = "http://127.0.0.1:" + managementPort + "/actuator/prometheus";
        assertStatus(get(endpoint).header("Accept", "text/plain").send(), 401);
        Res metrics = get(endpoint).bearer(user.accessToken()).header("Accept", "text/plain").send();
        assertStatus(metrics, 200);
        assertThat(metrics.body()).contains("hikaricp_connections_active{",
                "hikaricp_connections_max{", "hikaricp_connections_pending{");
        for (String series : new String[]{"http_server_requests_seconds_bucket", "http_server_requests_seconds_count"}) {
            assertThat(metrics.body().lines()).anyMatch(line -> line.startsWith(series + "{")
                    && line.contains("uri=\"/api/v1/health\"") && line.contains("status=\"200\""));
        }
        assertStatus(get("/actuator/prometheus").bearer(user.accessToken()).send(), 404);
    }
}
