package com.diagramio.domain.auth;

import com.diagramio.domain.TransactionRunner;
import com.diagramio.domain.exception.ConflictException;
import com.diagramio.domain.exception.UnauthorizedException;
import com.diagramio.domain.user.User;
import com.diagramio.domain.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Nghiệp vụ xác thực: đăng ký, đăng nhập (có rate limit), refresh (rotation + phát hiện dùng lại), đăng xuất. */
public class AuthService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordHasher passwordHasher;
    private final TokenIssuer tokenIssuer;
    private final TransactionRunner transactionRunner;
    private final Duration refreshTokenTtl;
    private final Clock clock;
    private final LoginRateLimiter loginRateLimiter;

    public AuthService(UserRepository userRepository,
                       RefreshTokenRepository refreshTokenRepository,
                       PasswordHasher passwordHasher,
                       TokenIssuer tokenIssuer,
                       TransactionRunner transactionRunner,
                       Duration refreshTokenTtl,
                       Clock clock) {
        this(userRepository, refreshTokenRepository, passwordHasher, tokenIssuer,
                transactionRunner, refreshTokenTtl, clock, LoginRateLimiter.NO_OP);
    }

    public AuthService(UserRepository userRepository,
                       RefreshTokenRepository refreshTokenRepository,
                       PasswordHasher passwordHasher,
                       TokenIssuer tokenIssuer,
                       TransactionRunner transactionRunner,
                       Duration refreshTokenTtl,
                       Clock clock,
                       LoginRateLimiter loginRateLimiter) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordHasher = passwordHasher;
        this.tokenIssuer = tokenIssuer;
        this.transactionRunner = transactionRunner;
        this.refreshTokenTtl = refreshTokenTtl;
        this.clock = clock;
        this.loginRateLimiter = loginRateLimiter != null ? loginRateLimiter : LoginRateLimiter.NO_OP;
    }

    public User register(String username, String email, String rawPassword) {
        String normalizedEmail = normalizeEmail(email);
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ConflictException("Email is already registered");
        }
        if (userRepository.existsByUsername(username)) {
            throw new ConflictException("Username is already taken");
        }
        User user = new User(UUID.randomUUID(), username, normalizedEmail, passwordHasher.hash(rawPassword),
                clock.instant());
        return userRepository.save(user);
    }

    public AuthTokens login(String email, String rawPassword) {
        String normalizedEmail = normalizeEmail(email);
        loginRateLimiter.checkAllowed(normalizedEmail);
        // Cùng một thông báo cho sai email và sai mật khẩu, để không lộ email nào đã đăng ký
        Optional<User> matched = userRepository.findByEmail(normalizedEmail)
                .filter(u -> passwordHasher.matches(rawPassword, u.passwordHash()));
        if (matched.isEmpty()) {
            loginRateLimiter.recordFailure(normalizedEmail);
            throw new UnauthorizedException("Invalid email or password");
        }
        loginRateLimiter.recordSuccess(normalizedEmail);
        return issueTokens(matched.get(), UUID.randomUUID());
    }

    /**
     * Đổi refresh token lấy cặp token mới; token cũ bị thu hồi ngay (rotation) và giữ nguyên {@code familyId}.
     * Nếu phát hiện refresh token đã bị thu hồi được gửi lại (reuse detection), lập tức thu hồi toàn bộ
     * chuỗi token thuộc cùng {@code familyId} và commit trước khi trả 401.
     */
    public AuthTokens refresh(String rawRefreshToken) {
        Optional<AuthTokens> rotated = transactionRunner.inTransaction(() -> {
            Optional<RefreshToken> found = refreshTokenRepository.findByTokenHash(hash(rawRefreshToken));
            if (found.isEmpty()) {
                return Optional.empty();
            }
            RefreshToken current = found.get();
            if (current.revoked()) {
                refreshTokenRepository.revokeByFamilyId(current.familyId());
                return Optional.empty();
            }
            if (!current.isUsable(clock.instant())) {
                return Optional.empty();
            }
            refreshTokenRepository.save(current.revoke());
            Optional<User> user = userRepository.findById(current.userId());
            if (user.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(issueTokens(user.get(), current.familyId()));
        });
        return rotated.orElseThrow(() -> new UnauthorizedException("Invalid or expired refresh token"));
    }

    /**
     * Thu hồi refresh token được gửi lên, chỉ khi nó thuộc người đang đăng nhập.
     * Token không tồn tại, đã thu hồi hoặc của người khác thì bỏ qua.
     */
    public void logout(UUID userId, String rawRefreshToken) {
        refreshTokenRepository.findByTokenHash(hash(rawRefreshToken))
                .filter(t -> t.userId().equals(userId))
                .filter(t -> !t.revoked())
                .ifPresent(t -> refreshTokenRepository.save(t.revoke()));
    }

    private AuthTokens issueTokens(User user, UUID familyId) {
        String rawRefreshToken = generateRefreshToken();
        Instant expiresAt = clock.instant().plus(refreshTokenTtl);
        refreshTokenRepository.save(
                new RefreshToken(UUID.randomUUID(), user.id(), familyId, hash(rawRefreshToken), expiresAt, false));
        return new AuthTokens(tokenIssuer.issueAccessToken(user), rawRefreshToken);
    }

    private static String generateRefreshToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
