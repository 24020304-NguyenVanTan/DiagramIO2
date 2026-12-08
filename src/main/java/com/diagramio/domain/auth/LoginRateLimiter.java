package com.diagramio.domain.auth;

/** Giới hạn tần suất đăng nhập sai theo khóa (email đã chuẩn hóa). */
public interface LoginRateLimiter {

    LoginRateLimiter NO_OP = new LoginRateLimiter() {
        @Override
        public void checkAllowed(String key) {
        }

        @Override
        public void recordFailure(String key) {
        }

        @Override
        public void recordSuccess(String key) {
        }
    };

    /** Kiểm tra khóa có đang bị tạm khóa do vượt ngưỡng không; nếu bị khóa thì ném TooManyRequestsException. */
    void checkAllowed(String key);

    /** Ghi nhận một lần đăng nhập thất bại. */
    void recordFailure(String key);

    /** Xóa bộ đếm thất bại sau khi đăng nhập thành công. */
    void recordSuccess(String key);
}

