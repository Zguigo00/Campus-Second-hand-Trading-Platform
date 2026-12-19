package com.campus.trading.domain.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import com.campus.trading.domain.user.UserRole;
import com.campus.trading.domain.user.UserStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    public static final ZoneId APP_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String REFRESH_KEY_PREFIX = "auth:refresh:";
    private static final String VALID_AFTER_PREFIX = "user:token_valid_after:";
    private static final String STATE_BANNED = "BANNED";
    private static final String STATE_ACTIVE_PREFIX = "ACTIVE:";

    private final UserMapper userMapper;
    private final StringRedisTemplate stateRedisTemplate;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final JwtProperties jwtProperties;
    private final TurnstileVerifier turnstileVerifier;

    public AuthService(
            UserMapper userMapper,
            @Qualifier("stateRedisTemplate") StringRedisTemplate stateRedisTemplate,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            JwtProperties jwtProperties,
            TurnstileVerifier turnstileVerifier
    ) {
        this.userMapper = userMapper;
        this.stateRedisTemplate = stateRedisTemplate;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.jwtProperties = jwtProperties;
        this.turnstileVerifier = turnstileVerifier;
    }

    public static String tokenValidAfterKey(Long userId) {
        return VALID_AFTER_PREFIX + userId;
    }

    public AuthTokens register(RegisterCommand cmd, String remoteIp) {
        turnstileVerifier.verify(cmd.turnstileToken(), "register", remoteIp);

        String normalizedEmail = cmd.email().trim().toLowerCase(Locale.ROOT);
        String normalizedStudentNo = cmd.studentNo().trim();

        Long existing = userMapper.selectCount(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getStudentNo, normalizedStudentNo)
                .or()
                .eq(UserEntity::getEmail, normalizedEmail));
        if (existing != null && existing > 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "Student number or email already registered");
        }

        Instant initialValidAfter = Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(1);
        UserEntity user = new UserEntity();
        user.setStudentNo(normalizedStudentNo);
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(cmd.password()));
        user.setNickname(cmd.nickname().trim());
        user.setCollegeId(cmd.collegeId());
        user.setMajor(cmd.major());
        user.setGrade(cmd.grade());
        user.setDefaultPickupPointId(cmd.defaultPickupPointId());
        user.setRole(UserRole.STUDENT);
        user.setStatus(UserStatus.ACTIVE);
        user.setCreditScore(100);
        user.setPositiveReviews(0);
        user.setTotalReviews(0);
        user.setTokenValidAfter(LocalDateTime.ofInstant(initialValidAfter, APP_ZONE));

        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.CONFLICT, "Student number or email already registered");
        }
        cacheActiveValidAfter(user.getId(), initialValidAfter);
        return issueTokens(user);
    }

    public AuthTokens login(String account, String password, String turnstileToken, String remoteIp) {
        turnstileVerifier.verify(turnstileToken, "login", remoteIp);

        String trimmed = account.trim();
        UserEntity user = userMapper.selectOne(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getStudentNo, trimmed)
                .or()
                .eq(UserEntity::getEmail, trimmed.toLowerCase(Locale.ROOT)));

        if (user == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Invalid account or password");
        }
        if (user.getStatus() == UserStatus.BANNED) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Account has been banned");
        }
        return issueTokens(user);
    }

    public AuthTokens refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Missing refresh token");
        }
        String storedPayload = stateRedisTemplate.opsForValue().getAndDelete(REFRESH_KEY_PREFIX + refreshToken);
        if (storedPayload == null || storedPayload.isBlank()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Invalid or expired refresh token");
        }

        String[] parts = storedPayload.split(":");
        if (parts.length != 2) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Malformed refresh token state");
        }
        Long userId;
        Instant issuedAt;
        try {
            userId = Long.parseLong(parts[0]);
            issuedAt = Instant.ofEpochMilli(Long.parseLong(parts[1]));
        } catch (NumberFormatException ex) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Malformed refresh token state");
        }

        if (!isAccessTokenValid(userId, issuedAt)) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Refresh token has been revoked");
        }

        UserEntity user = getActiveUser(userId);
        return issueTokens(user);
    }

    public void logout(Long userId, String refreshToken) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            stateRedisTemplate.delete(REFRESH_KEY_PREFIX + refreshToken);
        }
        revokeAccessTokens(userId);
    }

    public void revokeAccessTokens(Long userId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UserEntity user = userMapper.selectById(userId);
        if (user != null) {
            user.setTokenValidAfter(LocalDateTime.ofInstant(now, APP_ZONE));
            userMapper.updateById(user);
            if (user.getStatus() == UserStatus.BANNED) {
                stateRedisTemplate.opsForValue().set(tokenValidAfterKey(userId), STATE_BANNED, Duration.ofDays(7));
                return;
            }
        }
        cacheActiveValidAfter(userId, now);
    }

    public void markUserBanned(Long userId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UserEntity user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        user.setStatus(UserStatus.BANNED);
        user.setTokenValidAfter(LocalDateTime.ofInstant(now, APP_ZONE));
        userMapper.updateById(user);
        runAfterCommitSafely(userId, () ->
                stateRedisTemplate.opsForValue().set(tokenValidAfterKey(userId), STATE_BANNED, Duration.ofDays(7))
        );
    }

    public void markUserUnbanned(Long userId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UserEntity user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        user.setStatus(UserStatus.ACTIVE);
        user.setTokenValidAfter(LocalDateTime.ofInstant(now, APP_ZONE));
        userMapper.updateById(user);
        runAfterCommitSafely(userId, () -> cacheActiveValidAfter(userId, now));
    }

    public boolean isUserBanned(Long userId) {
        if (userId == null) {
            return true;
        }
        try {
            String state = stateRedisTemplate.opsForValue().get(tokenValidAfterKey(userId));
            if (STATE_BANNED.equals(state)) {
                return true;
            }
            if (state != null && state.startsWith(STATE_ACTIVE_PREFIX)) {
                return false;
            }
        } catch (Exception ex) {
            log.warn("redis-state unavailable while checking ban status for user {}, falling back to MySQL: {}",
                    userId, ex.getMessage());
        }
        UserEntity user = userMapper.selectById(userId);
        return user == null || user.getStatus() == UserStatus.BANNED;
    }

    private void runAfterCommitSafely(Long userId, Runnable action) {
        Runnable guarded = () -> {
            try {
                action.run();
            } catch (Exception ex) {
                log.error("Failed to sync token_valid_after state in redis-state for user {}; attempting eviction fallback: {}",
                        userId, ex.getMessage());
                try {
                    stateRedisTemplate.delete(tokenValidAfterKey(userId));
                } catch (Exception deleteEx) {
                    log.error("Fallback redis-state key delete also failed for user {}: {}", userId, deleteEx.getMessage());
                }
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    guarded.run();
                }
            });
        } else {
            guarded.run();
        }
    }

    public boolean isAccessTokenValid(Long userId, Instant issuedAt) {
        String state = stateRedisTemplate.opsForValue().get(tokenValidAfterKey(userId));
        if (state == null) {
            UserEntity user = userMapper.selectById(userId);
            if (user == null || user.getStatus() == UserStatus.BANNED) {
                stateRedisTemplate.opsForValue().set(tokenValidAfterKey(userId), STATE_BANNED, Duration.ofDays(1));
                return false;
            }
            Instant validAfter = user.getTokenValidAfter() != null
                    ? user.getTokenValidAfter().atZone(APP_ZONE).toInstant()
                    : Instant.EPOCH;
            cacheActiveValidAfter(userId, validAfter);
            return !issuedAt.isBefore(validAfter);
        }

        if (STATE_BANNED.equals(state)) {
            return false;
        }
        if (state.startsWith(STATE_ACTIVE_PREFIX)) {
            long validAfterMs = Long.parseLong(state.substring(STATE_ACTIVE_PREFIX.length()));
            return issuedAt.toEpochMilli() >= validAfterMs;
        }
        return false;
    }

    public UserEntity getActiveUser(Long userId) {
        UserEntity user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "User not found");
        }
        if (user.getStatus() == UserStatus.BANNED) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Account has been banned");
        }
        return user;
    }

    private AuthTokens issueTokens(UserEntity user) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        String accessToken = jwtTokenProvider.generateAccessToken(user.getId(), user.getRole().name());
        String refreshToken = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        stateRedisTemplate.opsForValue().set(
                REFRESH_KEY_PREFIX + refreshToken,
                user.getId() + ":" + now.toEpochMilli(),
                Duration.ofSeconds(jwtProperties.getRefreshTtlSeconds())
        );
        return new AuthTokens(accessToken, refreshToken, jwtProperties.getAccessTtlSeconds(), user);
    }

    private void cacheActiveValidAfter(Long userId, Instant validAfter) {
        stateRedisTemplate.opsForValue().set(
                tokenValidAfterKey(userId),
                STATE_ACTIVE_PREFIX + validAfter.truncatedTo(ChronoUnit.MILLIS).toEpochMilli(),
                Duration.ofDays(7)
        );
    }

    public record RegisterCommand(
            String studentNo,
            String email,
            String password,
            String nickname,
            Long collegeId,
            String major,
            String grade,
            Long defaultPickupPointId,
            String turnstileToken
    ) { }

    public record AuthTokens(
            String accessToken,
            String refreshToken,
            long expiresInSeconds,
            UserEntity user
    ) { }
}
