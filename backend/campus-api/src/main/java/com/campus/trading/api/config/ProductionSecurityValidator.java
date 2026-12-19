package com.campus.trading.api.config;

import com.campus.trading.common.security.JwtProperties;
import com.campus.trading.domain.auth.TurnstileProperties;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

@Component
@Profile("prod")
public class ProductionSecurityValidator implements InitializingBean {

    private final JwtProperties jwtProperties;
    private final TurnstileProperties turnstileProperties;

    public ProductionSecurityValidator(JwtProperties jwtProperties, TurnstileProperties turnstileProperties) {
        this.jwtProperties = jwtProperties;
        this.turnstileProperties = turnstileProperties;
    }

    @Override
    public void afterPropertiesSet() {
        String jwtSecret = jwtProperties.getSecret();
        if (jwtSecret == null
                || jwtSecret.isBlank()
                || jwtSecret.startsWith("dev-only-")
                || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("Production JWT secret must be explicitly configured (>= 32 bytes, non-dev)");
        }

        if (turnstileProperties.isEnabled()) {
            if (turnstileProperties.getSecret() == null || turnstileProperties.getSecret().isBlank()) {
                throw new IllegalStateException("Production Turnstile secret must be configured when Turnstile is enabled");
            }
            if (turnstileProperties.getAllowedHostnames() == null || turnstileProperties.getAllowedHostnames().isEmpty()) {
                throw new IllegalStateException("Production Turnstile allowed-hostnames must not be empty");
            }
            for (String rawHost : turnstileProperties.getAllowedHostnames()) {
                String host = rawHost != null ? rawHost.trim().toLowerCase(Locale.ROOT) : "";
                if (host.equals("localhost") || host.equals("127.0.0.1") || host.equals("::1")) {
                    throw new IllegalStateException("Production Turnstile allowed-hostnames must not include localhost/loopback");
                }
            }
        }
    }
}
