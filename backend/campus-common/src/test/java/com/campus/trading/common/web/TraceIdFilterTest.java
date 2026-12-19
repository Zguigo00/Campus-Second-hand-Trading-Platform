package com.campus.trading.common.web;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    @Test
    void preservesValidTraceIdHeaderAndClearsMdcAfterRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/health");
        request.addHeader(TraceIdFilter.HEADER_NAME, "req-abc-123");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> observedMdc = new AtomicReference<>();

        FilterChain chain = (req, res) -> observedMdc.set(MDC.get(TraceIdFilter.MDC_KEY));

        filter.doFilter(request, response, chain);

        assertThat(observedMdc.get()).isEqualTo("req-abc-123");
        assertThat(response.getHeader(TraceIdFilter.HEADER_NAME)).isEqualTo("req-abc-123");
        assertThat(MDC.get(TraceIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void replacesInvalidOrInjectedTraceIdHeaderWithFreshUuid() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/health");
        request.addHeader(TraceIdFilter.HEADER_NAME, "bad\r\ninjected-log-line");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> observedMdc = new AtomicReference<>();

        FilterChain chain = (req, res) -> observedMdc.set(MDC.get(TraceIdFilter.MDC_KEY));

        filter.doFilter(request, response, chain);

        assertThat(observedMdc.get())
                .isNotNull()
                .isNotEqualTo("bad\r\ninjected-log-line")
                .matches("^[a-zA-Z0-9-]{1,64}$");
        assertThat(response.getHeader(TraceIdFilter.HEADER_NAME)).isEqualTo(observedMdc.get());
        assertThat(MDC.get(TraceIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void replacesOversizedTraceIdHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/health");
        String oversized = "a".repeat(65);
        request.addHeader(TraceIdFilter.HEADER_NAME, oversized);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> { });

        assertThat(response.getHeader(TraceIdFilter.HEADER_NAME))
                .isNotEqualTo(oversized)
                .matches("^[a-zA-Z0-9-]{1,64}$");
    }
}
