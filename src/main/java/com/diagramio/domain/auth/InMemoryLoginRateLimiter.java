package com.diagramio.domain.auth;

import com.diagramio.domain.exception.TooManyRequestsException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bộ giới hạn tần suất đăng nhập sai theo cửa sổ trượt trong bộ nhớ (Java thuần).
 * Nếu đăng nhập sai vượt quá {@code maxAttempts} lần trong khoảng {@code window} thì chặn với 429.
 */
public class InMemoryLoginRateLimiter implements LoginRateLimiter {

    private final int maxAttempts;
    private final Duration window;
    private final Clock clock;
    private final Map<String, Deque<Instant>> failuresByKey = new ConcurrentHashMap<>();

    public InMemoryLoginRateLimiter(int maxAttempts, Duration window, Clock clock) {
        if (maxAttempts <= 0) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        if (window == null || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("window must be positive");
        }
        this.maxAttempts = maxAttempts;
        this.window = window;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public void checkAllowed(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        Deque<Instant> timestamps = failuresByKey.get(key);
        if (timestamps == null) {
            return;
        }
        Instant now = clock.instant();
        synchronized (timestamps) {
            pruneExpired(timestamps, now);
            if (timestamps.size() >= maxAttempts) {
                Instant oldest = timestamps.peekFirst();
                long retryAfter = oldest == null
                        ? window.toSeconds()
                        : Math.max(1L, Duration.between(now, oldest.plus(window)).toSeconds());
                throw new TooManyRequestsException(
                        "Too many failed login attempts. Please try again later.", retryAfter);
            }
            if (timestamps.isEmpty()) {
                failuresByKey.remove(key, timestamps);
            }
        }
    }

    @Override
    public void recordFailure(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        Instant now = clock.instant();
        Deque<Instant> timestamps = failuresByKey.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            pruneExpired(timestamps, now);
            timestamps.addLast(now);
        }
    }

    @Override
    public void recordSuccess(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        failuresByKey.remove(key);
    }

    private void pruneExpired(Deque<Instant> timestamps, Instant now) {
        Instant cutoff = now.minus(window);
        while (!timestamps.isEmpty() && !timestamps.peekFirst().isAfter(cutoff)) {
            timestamps.pollFirst();
        }
    }
}

