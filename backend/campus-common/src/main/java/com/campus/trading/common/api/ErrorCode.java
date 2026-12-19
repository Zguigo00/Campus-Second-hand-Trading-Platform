package com.campus.trading.common.api;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    SUCCESS(HttpStatus.OK, 0, "ok"),
    BAD_REQUEST(HttpStatus.BAD_REQUEST, 40000, "Invalid request"),
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, 40001, "Validation failed"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, 40100, "Unauthorized"),
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, 40101, "Token expired"),
    FORBIDDEN(HttpStatus.FORBIDDEN, 40300, "Forbidden"),
    TURNSTILE_FAILED(HttpStatus.FORBIDDEN, 40301, "Human verification failed"),
    NOT_FOUND(HttpStatus.NOT_FOUND, 40400, "Resource not found"),
    CONFLICT(HttpStatus.CONFLICT, 40900, "Resource conflict"),
    IDEMPOTENT_REPLAY(HttpStatus.CONFLICT, 40901, "Duplicate request rejected"),
    ITEM_OUT_OF_STOCK(HttpStatus.CONFLICT, 40902, "Item is out of stock"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, 42900, "Too many requests"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, 50000, "Internal server error");

    private final HttpStatus httpStatus;
    private final int code;
    private final String defaultMessage;

    ErrorCode(HttpStatus httpStatus, int code, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.code = code;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public int getCode() {
        return code;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}
