package com.aicard.entitlement.exception;

import lombok.Getter;

@Getter
public class EntitlementException extends RuntimeException {

    public static final int CODE_PARAM_ERROR = -2;
    public static final int CODE_DUPLICATE_REQUEST = -6;
    public static final int CODE_INSUFFICIENT_CREDITS = -7000;

    private final int code;

    public EntitlementException(int code, String message) {
        super(message);
        this.code = code;
    }
}
