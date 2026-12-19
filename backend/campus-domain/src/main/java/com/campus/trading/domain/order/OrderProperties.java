package com.campus.trading.domain.order;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@ConfigurationProperties(prefix = "app.order")
public class OrderProperties {

    private Duration confirmTimeout = Duration.ofHours(24);
    private Duration meetupTimeout = Duration.ofDays(7);
    private Duration lockTtl = Duration.ofSeconds(10);
    private boolean schedulersEnabled = true;

    public Duration getConfirmTimeout() {
        return confirmTimeout;
    }

    public void setConfirmTimeout(Duration confirmTimeout) {
        this.confirmTimeout = confirmTimeout;
    }

    public Duration getMeetupTimeout() {
        return meetupTimeout;
    }

    public void setMeetupTimeout(Duration meetupTimeout) {
        this.meetupTimeout = meetupTimeout;
    }

    public Duration getLockTtl() {
        return lockTtl;
    }

    public void setLockTtl(Duration lockTtl) {
        this.lockTtl = lockTtl;
    }

    public boolean isSchedulersEnabled() {
        return schedulersEnabled;
    }

    public void setSchedulersEnabled(boolean schedulersEnabled) {
        this.schedulersEnabled = schedulersEnabled;
    }
}
