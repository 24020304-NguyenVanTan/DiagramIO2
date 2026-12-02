package com.diagramio.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cấu hình Caffeine in-memory cache cho dữ liệu đọc nhiều:
 * - {@code shareByToken}: kết quả tra X-Share-Token và GET /shares/{token}.
 * - {@code diagramById}: chi tiết sơ đồ theo id (chỉ dùng ngoài transaction).
 */
@Configuration
@EnableCaching
public class CacheConfig {

    public static final String SHARE_BY_TOKEN = "shareByToken";
    public static final String DIAGRAM_BY_ID = "diagramById";

    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager(SHARE_BY_TOKEN, DIAGRAM_BY_ID);
        manager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(10_000)
                .expireAfterWrite(Duration.ofMinutes(10)));
        return manager;
    }
}
