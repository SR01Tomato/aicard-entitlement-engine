package com.aicard.entitlement.exception;

/**
 * Thrown when database unique constraint (uk_user_id / uk_last_idempotency_key) is violated under concurrency.
 */
public class UniqueConstraintViolationException extends RuntimeException {
    public UniqueConstraintViolationException(String message) {
        super(message);
    }
}
