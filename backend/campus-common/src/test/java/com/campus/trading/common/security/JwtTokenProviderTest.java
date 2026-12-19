package com.campus.trading.common.security;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenProviderTest {

    private static final String SECRET = "this-is-a-strong-test-secret-key-at-least-32-bytes";

    @Test
    void generatesAndParsesValidAccessToken() {
        JwtProperties props = new JwtProperties();
        props.setSecret(SECRET);
        props.setAccessTtlSeconds(1800);
        JwtTokenProvider provider = new JwtTokenProvider(props);

        String token = provider.generateAccessToken(42L, "STUDENT");
        JwtTokenProvider.ParsedJwt parsed = provider.parseAndValidate(token);

        assertThat(parsed.userId()).isEqualTo(42L);
        assertThat(parsed.role()).isEqualTo("STUDENT");
        assertThat(parsed.issuedAt()).isBeforeOrEqualTo(Instant.now().plusSeconds(5));
        assertThat(parsed.expiresAt()).isAfter(Instant.now());
    }

    @Test
    void rejectsExpiredTokenWithTokenExpiredErrorCode() {
        JwtProperties props = new JwtProperties();
        props.setSecret(SECRET);
        props.setAccessTtlSeconds(-10);
        JwtTokenProvider provider = new JwtTokenProvider(props);

        String expired = provider.generateAccessToken(42L, "STUDENT");

        assertThatThrownBy(() -> provider.parseAndValidate(expired))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_EXPIRED);
    }

    @Test
    void rejectsTamperedTokenSignature() {
        JwtProperties props = new JwtProperties();
        props.setSecret(SECRET);
        props.setAccessTtlSeconds(1800);
        JwtTokenProvider provider = new JwtTokenProvider(props);

        String token = provider.generateAccessToken(42L, "STUDENT");
        String tampered = token.substring(0, token.length() - 2) + "XX";

        assertThatThrownBy(() -> provider.parseAndValidate(tampered))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }
}
