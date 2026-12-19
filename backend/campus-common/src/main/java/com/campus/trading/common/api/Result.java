package com.campus.trading.common.api;

import com.campus.trading.common.web.TraceIdFilter;
import org.slf4j.MDC;

import java.time.Instant;

public record Result<T>(
        int code,
        String message,
        T data,
        String traceId,
        long timestamp
) {
    public static <T> Result<T> ok(T data) {
        return new Result<>(
                ErrorCode.SUCCESS.getCode(),
                ErrorCode.SUCCESS.getDefaultMessage(),
                data,
                MDC.get(TraceIdFilter.MDC_KEY),
                Instant.now().toEpochMilli()
        );
    }

    public static Result<Void> ok() {
        return ok(null);
    }

    public static Result<Void> fail(ErrorCode errorCode) {
        return fail(errorCode, errorCode.getDefaultMessage());
    }

    public static Result<Void> fail(ErrorCode errorCode, String message) {
        return new Result<>(
                errorCode.getCode(),
                message != null && !message.isBlank() ? message : errorCode.getDefaultMessage(),
                null,
                MDC.get(TraceIdFilter.MDC_KEY),
                Instant.now().toEpochMilli()
        );
    }
}
