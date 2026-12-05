package com.ticketing.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),

    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "Authentication required"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Invalid email or password"),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "Invalid refresh token"),

    ACCESS_DENIED(HttpStatus.FORBIDDEN, "Access denied"),

    EVENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Event not found"),
    RESERVATION_NOT_FOUND(HttpStatus.NOT_FOUND, "Reservation not found"),

    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "Email is already registered"),
    EVENT_ALREADY_STARTED(HttpStatus.CONFLICT, "Event has already started"),
    CAPACITY_BELOW_RESERVED(HttpStatus.CONFLICT, "Capacity cannot be lower than the seats already reserved"),
    NOT_ENOUGH_SEATS(HttpStatus.CONFLICT, "Not enough seats available"),
    INVALID_RESERVATION_STATE(HttpStatus.CONFLICT, "A cancelled reservation cannot be confirmed"),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "Resource was modified by another request"),
    IDEMPOTENCY_KEY_IN_PROGRESS(HttpStatus.CONFLICT, "A request with this Idempotency-Key is still being processed"),

    IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_CONTENT, "Idempotency-Key was already used with a different request"),

    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many requests"),

    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }
}
