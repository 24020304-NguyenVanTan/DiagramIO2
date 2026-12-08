package com.diagramio.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.diagramio.domain.exception.TooManyRequestsException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class InMemoryLoginRateLimiterTest {

    @Test
    void blocksAfterMaxAttemptsAndUnblocksAfterWindowExpires() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-08T00:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };

        InMemoryLoginRateLimiter limiter = new InMemoryLoginRateLimiter(3, Duration.ofMinutes(10), mutableClock);

        limiter.recordFailure("alice@example.com");
        limiter.recordFailure("alice@example.com");
        assertThatCode(() -> limiter.checkAllowed("alice@example.com")).doesNotThrowAnyException();

        limiter.recordFailure("alice@example.com");
        assertThatThrownBy(() -> limiter.checkAllowed("alice@example.com"))
                .isInstanceOf(TooManyRequestsException.class)
                .satisfies(ex -> assertThat(((TooManyRequestsException) ex).retryAfterSeconds()).isGreaterThan(0));

        // Tài khoản khác không bị ảnh hưởng
        assertThatCode(() -> limiter.checkAllowed("bob@example.com")).doesNotThrowAnyException();

        // Sau khi qua cửa sổ 10 phút thì được thử lại
        now.set(now.get().plus(Duration.ofMinutes(10)).plusSeconds(1));
        assertThatCode(() -> limiter.checkAllowed("alice@example.com")).doesNotThrowAnyException();
    }

    @Test
    void recordSuccessClearsPreviousFailures() {
        Clock fixed = Clock.fixed(Instant.parse("2026-12-08T00:00:00Z"), ZoneOffset.UTC);
        InMemoryLoginRateLimiter limiter = new InMemoryLoginRateLimiter(2, Duration.ofMinutes(10), fixed);

        limiter.recordFailure("alice@example.com");
        limiter.recordSuccess("alice@example.com");
        limiter.recordFailure("alice@example.com");

        assertThatCode(() -> limiter.checkAllowed("alice@example.com")).doesNotThrowAnyException();
    }
}

