package com.campus.trading.domain.auth;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.common.security.JwtTokenProvider;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import com.campus.trading.domain.user.UserRole;
import com.campus.trading.domain.user.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private StringRedisTemplate stateRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    @Mock
    private TurnstileVerifier turnstileVerifier;

    private PasswordEncoder passwordEncoder;
    private JwtTokenProvider jwtTokenProvider;
    private AuthService authService;
    private final Map<String, String> fakeStateStore = new HashMap<>();

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        JwtProperties jwtProps = new JwtProperties();
        jwtProps.setSecret("auth-service-test-secret-key-must-be-at-least-32-bytes");
        jwtProps.setAccessTtlSeconds(1800);
        jwtProps.setRefreshTtlSeconds(604800);
        jwtTokenProvider = new JwtTokenProvider(jwtProps);

        lenient().when(stateRedisTemplate.opsForValue()).thenReturn(valueOps);
        lenient().when(valueOps.get(anyString())).thenAnswer(inv -> fakeStateStore.get(inv.getArgument(0)));
        lenient().when(valueOps.getAndDelete(anyString())).thenAnswer(inv -> fakeStateStore.remove(inv.getArgument(0)));
        lenient().doAnswer(inv -> {
            fakeStateStore.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(valueOps).set(anyString(), anyString(), any());
        lenient().when(stateRedisTemplate.delete(anyString())).thenAnswer(inv -> fakeStateStore.remove(inv.getArgument(0)) != null);

        authService = new AuthService(userMapper, stateRedisTemplate, passwordEncoder, jwtTokenProvider, jwtProps, turnstileVerifier);
    }

    @Test
    void registerHashesPasswordAndIssuesDualTokens() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            UserEntity u = inv.getArgument(0);
            u.setId(100L);
            return 1;
        }).when(userMapper).insert(any(UserEntity.class));

        AuthService.AuthTokens tokens = authService.register(
                new AuthService.RegisterCommand("20260001", "stu@campus.edu.cn", "Secret123!", "小明", 1L, "软件工程", "2024", 1L, "tok"),
                "127.0.0.1"
        );

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).insert(captor.capture());
        UserEntity saved = captor.getValue();
        assertThat(saved.getPasswordHash()).isNotEqualTo("Secret123!");
        assertThat(passwordEncoder.matches("Secret123!", saved.getPasswordHash())).isTrue();
        assertThat(saved.getRole()).isEqualTo(UserRole.STUDENT);
        assertThat(saved.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(tokens.accessToken()).isNotBlank();
        assertThat(tokens.refreshToken()).isNotBlank();
    }

    @Test
    void refreshRotatesTokenAndRejectsReuseOfOldRefreshToken() {
        UserEntity user = activeUser(200L, Instant.now().minusSeconds(60));
        when(userMapper.selectOne(any())).thenReturn(user);
        when(userMapper.selectById(200L)).thenReturn(user);

        AuthService.AuthTokens initial = authService.login("20260002", "Secret123!", "tok", "127.0.0.1");
        AuthService.AuthTokens rotated = authService.refresh(initial.refreshToken());

        assertThat(rotated.refreshToken()).isNotEqualTo(initial.refreshToken());
        assertThatThrownBy(() -> authService.refresh(initial.refreshToken()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void logoutUpdatesTokenValidAfterAndInvalidatesOldAccessToken() {
        UserEntity user = activeUser(300L, Instant.now().minusSeconds(60));
        when(userMapper.selectById(300L)).thenReturn(user);
        Instant issuedBeforeLogout = Instant.now().minusSeconds(5);

        authService.logout(300L, "some-refresh-token");

        verify(userMapper).updateById(any(UserEntity.class));
        assertThat(authService.isAccessTokenValid(300L, issuedBeforeLogout)).isFalse();
    }

    @Test
    void redisStateMissFallsBackToMysqlAndRejectsRevokedOrBannedToken() {
        Instant validAfter = Instant.now();
        UserEntity user = activeUser(400L, validAfter);
        when(userMapper.selectById(400L)).thenReturn(user);
        fakeStateStore.clear();

        boolean staleValid = authService.isAccessTokenValid(400L, validAfter.minusSeconds(10));
        assertThat(staleValid).isFalse();
        assertThat(fakeStateStore).containsKey(AuthService.tokenValidAfterKey(400L));

        user.setStatus(UserStatus.BANNED);
        fakeStateStore.clear();
        boolean bannedValid = authService.isAccessTokenValid(400L, validAfter.plusSeconds(10));
        assertThat(bannedValid).isFalse();
    }

    @Test
    void refreshRejectsTokenIssuedBeforeLogout() {
        UserEntity user = activeUser(500L, Instant.now().minusSeconds(60));
        when(userMapper.selectOne(any())).thenReturn(user);
        when(userMapper.selectById(500L)).thenReturn(user);

        AuthService.AuthTokens sessionA = authService.login("2026000500", "Secret123!", "tok", "127.0.0.1");
        AuthService.AuthTokens sessionB = authService.login("2026000500", "Secret123!", "tok", "127.0.0.1");

        // Logout session A revokes all earlier sessions via token_valid_after
        authService.logout(500L, sessionA.refreshToken());

        // Advance valid_after slightly in case both occurred in same millisecond
        fakeStateStore.put(
                AuthService.tokenValidAfterKey(500L),
                "ACTIVE:" + Instant.now().plusMillis(50).toEpochMilli()
        );

        assertThatThrownBy(() -> authService.refresh(sessionB.refreshToken()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void tokenValidAfterUsesAsiaShanghaiZoneAndMillisecondPrecision() {
        Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UserEntity user = activeUser(600L, before.minusSeconds(60));
        when(userMapper.selectById(600L)).thenReturn(user);

        authService.revokeAccessTokens(600L);

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).updateById(captor.capture());
        LocalDateTime persisted = captor.getValue().getTokenValidAfter();
        Instant persistedAsShanghai = persisted.atZone(ZoneId.of("Asia/Shanghai")).toInstant();

        assertThat(persistedAsShanghai).isBetween(before, Instant.now().plusSeconds(1));
        assertThat(persisted.getNano() % 1_000_000).isZero();
    }

    @Test
    void registerMapsDuplicateKeyExceptionToConflict() {
        when(userMapper.selectCount(any())).thenReturn(0L);
        when(userMapper.insert(any(UserEntity.class))).thenThrow(new DuplicateKeyException("Duplicate entry"));

        assertThatThrownBy(() -> authService.register(
                new AuthService.RegisterCommand("20260099", "dup@campus.edu.cn", "Secret123!", "重复", 1L, null, null, 1L, "tok"),
                "127.0.0.1"
        ))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void markUserBannedHandlesTransientRedisFailureGracefullyAndIsUserBannedReflectsState() {
        UserEntity user = activeUser(55L, Instant.now().minusSeconds(60));
        when(userMapper.selectById(55L)).thenReturn(user);
        doThrow(new RuntimeException("redis-state timeout"))
                .when(valueOps).set(eq(AuthService.tokenValidAfterKey(55L)), eq("BANNED"), any());

        // Must not throw after MySQL update succeeds
        authService.markUserBanned(55L);

        verify(userMapper).updateById(any(UserEntity.class));
        verify(stateRedisTemplate).delete(AuthService.tokenValidAfterKey(55L));

        fakeStateStore.put(AuthService.tokenValidAfterKey(55L), "BANNED");
        assertThat(authService.isUserBanned(55L)).isTrue();
    }

    private UserEntity activeUser(Long id, Instant tokenValidAfter) {
        UserEntity user = new UserEntity();
        user.setId(id);
        user.setStudentNo("2026000" + id);
        user.setEmail("u" + id + "@campus.edu.cn");
        user.setNickname("测试同学");
        user.setPasswordHash(passwordEncoder.encode("Secret123!"));
        user.setRole(UserRole.STUDENT);
        user.setStatus(UserStatus.ACTIVE);
        user.setCreditScore(100);
        user.setTokenValidAfter(LocalDateTime.ofInstant(tokenValidAfter, ZoneId.of("Asia/Shanghai")));
        return user;
    }
}
