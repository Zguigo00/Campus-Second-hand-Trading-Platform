package com.campus.trading.api.config;

import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.domain.auth.TurnstileProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionSecurityValidatorTest {

    @Test
    void rejectsDefaultDevJwtSecretInProduction() {
        JwtProperties jwt = new JwtProperties();
        jwt.setSecret("dev-only-jwt-secret-key-please-override-in-production-32bytes");
        TurnstileProperties turnstile = validTurnstile();

        ProductionSecurityValidator validator = new ProductionSecurityValidator(jwt, turnstile);

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT");
    }

    @Test
    void rejectsLocalhostInProductionTurnstileHostnames() {
        JwtProperties jwt = validJwt();
        TurnstileProperties turnstile = validTurnstile();
        turnstile.setAllowedHostnames(List.of("campus.example.com", "localhost"));

        ProductionSecurityValidator validator = new ProductionSecurityValidator(jwt, turnstile);

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("localhost");
    }

    @Test
    void rejectsEmptyTurnstileHostnamesOrSecretWhenEnabledInProduction() {
        JwtProperties jwt = validJwt();
        TurnstileProperties turnstile = new TurnstileProperties();
        turnstile.setEnabled(true);
        turnstile.setSecret("");
        turnstile.setAllowedHostnames(List.of("campus.example.com"));

        ProductionSecurityValidator validator = new ProductionSecurityValidator(jwt, turnstile);

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Turnstile");
    }

    @Test
    void passesValidProductionConfigurationAndHasPrometheusRegistryOnClasspath() throws Exception {
        ProductionSecurityValidator validator = new ProductionSecurityValidator(validJwt(), validTurnstile());

        assertThatCode(validator::afterPropertiesSet).doesNotThrowAnyException();
        assertThat(Class.forName("io.micrometer.prometheusmetrics.PrometheusMeterRegistry")).isNotNull();
    }

    private JwtProperties validJwt() {
        JwtProperties jwt = new JwtProperties();
        jwt.setSecret("prod-random-9f2a8b1c4d7e6f0a3b5c8d2e1f4a7b9c");
        return jwt;
    }

    private TurnstileProperties validTurnstile() {
        TurnstileProperties turnstile = new TurnstileProperties();
        turnstile.setEnabled(true);
        turnstile.setSecret("0x4AAAAAA_prod_secret");
        turnstile.setAllowedHostnames(List.of("campus.example.com"));
        return turnstile;
    }
}
