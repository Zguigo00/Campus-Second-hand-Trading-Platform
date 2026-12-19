package com.campus.trading.domain.auth;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class TurnstileVerifierTest {

    private MockRestServiceServer mockServer;
    private TurnstileProperties properties;
    private TurnstileVerifier verifier;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        mockServer = MockRestServiceServer.bindTo(builder).build();
        properties = new TurnstileProperties();
        properties.setEnabled(true);
        properties.setSecret("turnstile-secret-123");
        properties.setAllowedHostnames(List.of("campus.example.com"));
        verifier = new TurnstileVerifier(properties, builder.build());
    }

    @Test
    void passesWhenSuccessActionAndHostnameMatch() {
        mockServer.expect(requestTo(TurnstileVerifier.SITEVERIFY_URL))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        "{\"success\":true,\"action\":\"register\",\"hostname\":\"campus.example.com\"}",
                        MediaType.APPLICATION_JSON
                ));

        assertThatCode(() -> verifier.verify("valid-token", "register", "203.0.113.10"))
                .doesNotThrowAnyException();
        mockServer.verify();
    }

    @Test
    void rejectsWhenActionMismatches() {
        mockServer.expect(requestTo(TurnstileVerifier.SITEVERIFY_URL))
                .andRespond(withSuccess(
                        "{\"success\":true,\"action\":\"login\",\"hostname\":\"campus.example.com\"}",
                        MediaType.APPLICATION_JSON
                ));

        assertThatThrownBy(() -> verifier.verify("valid-token", "register", "203.0.113.10"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TURNSTILE_FAILED);
    }

    @Test
    void rejectsWhenHostnameNotInProductionAllowlist() {
        mockServer.expect(requestTo(TurnstileVerifier.SITEVERIFY_URL))
                .andRespond(withSuccess(
                        "{\"success\":true,\"action\":\"register\",\"hostname\":\"localhost\"}",
                        MediaType.APPLICATION_JSON
                ));

        assertThatThrownBy(() -> verifier.verify("valid-token", "register", "203.0.113.10"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TURNSTILE_FAILED);
    }

    @Test
    void failsClosedWhenSiteverifyReturnsServerError() {
        mockServer.expect(requestTo(TurnstileVerifier.SITEVERIFY_URL))
                .andRespond(withServerError());

        assertThatThrownBy(() -> verifier.verify("valid-token", "register", "203.0.113.10"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TURNSTILE_FAILED);
    }

    @Test
    void skipsVerificationWhenDisabled() {
        properties.setEnabled(false);
        assertThatCode(() -> verifier.verify(null, "login", "127.0.0.1"))
                .doesNotThrowAnyException();
    }
}
