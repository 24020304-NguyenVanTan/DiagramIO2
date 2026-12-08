package com.diagramio.domain.exception;

/** Quá giới hạn tần suất gọi API (ví dụ đăng nhập sai quá nhiều lần) -> HTTP 429 Too Many Requests. */
public class TooManyRequestsException extends DomainException {

    private final long retryAfterSeconds;

    public TooManyRequestsException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}

