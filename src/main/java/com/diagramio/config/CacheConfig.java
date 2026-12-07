package com.diagramio.config;

import java.time.Duration;
import java.util.Set;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * Cấu hình Redis cache dùng chung giữa nhiều instance app:
 * - {@code shareByToken}: kết quả tra X-Share-Token và GET /shares/{token}.
 * - {@code diagramById}: chi tiết sơ đồ theo id (chỉ dùng ngoài transaction).
 */
@Configuration
@EnableCaching
public class CacheConfig {

    public static final String SHARE_BY_TOKEN = "shareByToken";
    public static final String DIAGRAM_BY_ID = "diagramById";

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory) {
        RedisCacheConfiguration config = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofMinutes(10))
                .disableCachingNullValues();
        return RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(config)
                .initialCacheNames(Set.of(SHARE_BY_TOKEN, DIAGRAM_BY_ID))
                .build();
    }
}
