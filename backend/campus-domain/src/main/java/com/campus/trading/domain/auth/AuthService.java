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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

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

        Instant initialValidAfter = Instant.now().minusSeconds(1);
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
        user.setTokenValidAfter(LocalDateTime.ofInstant(initialValidAfter, ZoneOffset.UTC));

        userMapper.insert(user);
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
        String storedUserId = stateRedisTemplate.opsForValue().getAndDelete(REFRESH_KEY_PREFIX + refreshToken);
        if (storedUserId == null || storedUserId.isBlank()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "Invalid or expired refresh token");
        }

        Long userId = Long.parseLong(storedUserId);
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
        Instant now = Instant.now();
        UserEntity user = userMapper.selectById(userId);
        if (user != null) {
            user.setTokenValidAfter(LocalDateTime.ofInstant(now, ZoneOffset.UTC));
            userMapper.updateById(user);
            if (user.getStatus() == UserStatus.BANNED) {
                stateRedisTemplate.opsForValue().set(tokenValidAfterKey(userId), STATE_BANNED, Duration.ofDays(7));
                return;
            }
        }
        cacheActiveValidAfter(userId, now);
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
                    ? user.getTokenValidAfter().toInstant(ZoneOffset.UTC)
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
        String accessToken = jwtTokenProvider.generateAccessToken(user.getId(), user.getRole().name());
        String refreshToken = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        stateRedisTemplate.opsForValue().set(
                REFRESH_KEY_PREFIX + refreshToken,
                String.valueOf(user.getId()),
                Duration.ofSeconds(jwtProperties.getRefreshTtlSeconds())
        );
        return new AuthTokens(accessToken, refreshToken, jwtProperties.getAccessTtlSeconds(), user);
    }

    private void cacheActiveValidAfter(Long userId, Instant validAfter) {
        stateRedisTemplate.opsForValue().set(
                tokenValidAfterKey(userId),
                STATE_ACTIVE_PREFIX + validAfter.toEpochMilli(),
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
