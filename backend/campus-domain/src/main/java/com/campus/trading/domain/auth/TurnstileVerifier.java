package com.campus.trading.domain.auth;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.util.List;

@Component
@EnableConfigurationProperties(TurnstileProperties.class)
public class TurnstileVerifier {

    public static final String SITEVERIFY_URL = "https://challenges.cloudflare.com/turnstile/v0/siteverify";
    private static final Logger log = LoggerFactory.getLogger(TurnstileVerifier.class);

    private final TurnstileProperties properties;
    private final RestClient restClient;

    @Autowired
    public TurnstileVerifier(TurnstileProperties properties) {
        this(properties, createDefaultRestClient());
    }

    TurnstileVerifier(TurnstileProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    private static RestClient createDefaultRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(5000);
        return RestClient.builder().requestFactory(factory).build();
    }

    public void verify(String token, String expectedAction, String remoteIp) {
        if (!properties.isEnabled()) {
            return;
        }
        if (token == null || token.isBlank() || token.length() > 2048
                || properties.getSecret() == null || properties.getSecret().isBlank()
                || properties.getAllowedHostnames().isEmpty()) {
            throw new BusinessException(ErrorCode.TURNSTILE_FAILED, "Human verification failed");
        }

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("secret", properties.getSecret());
        form.add("response", token);
        if (remoteIp != null && !remoteIp.isBlank()) {
            form.add("remoteip", remoteIp);
        }

        SiteverifyResponse body;
        try {
            body = restClient.post()
                    .uri(SITEVERIFY_URL)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(SiteverifyResponse.class);
        } catch (Exception ex) {
            log.warn("Turnstile siteverify call failed (fail-closed): {}", ex.getMessage());
            throw new BusinessException(ErrorCode.TURNSTILE_FAILED, "Human verification unavailable");
        }

        if (body == null || !body.success()
                || !expectedAction.equals(body.action())
                || body.hostname() == null
                || !properties.getAllowedHostnames().contains(body.hostname())) {
            throw new BusinessException(ErrorCode.TURNSTILE_FAILED, "Human verification failed");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SiteverifyResponse(
            boolean success,
            String action,
            String hostname,
            @JsonProperty("error-codes") List<String> errorCodes
    ) { }
}
