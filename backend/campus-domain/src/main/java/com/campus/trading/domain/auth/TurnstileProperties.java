package com.campus.trading.domain.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "app.turnstile")
public class TurnstileProperties {

    private boolean enabled = false;
    private String secret = "";
    private List<String> allowedHostnames = new ArrayList<>();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getSecret() {
        return secret;
    }

    public void setSecret(String secret) {
        this.secret = secret;
    }

    public List<String> getAllowedHostnames() {
        return allowedHostnames;
    }

    public void setAllowedHostnames(List<String> allowedHostnames) {
        this.allowedHostnames = allowedHostnames != null ? allowedHostnames : new ArrayList<>();
    }
}
