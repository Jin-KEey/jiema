package com.apistation.openapi.internal.application;

public final class OpenApiAuthenticationException extends RuntimeException {

    private final Reason reason;

    private OpenApiAuthenticationException(Reason reason) {
        super("Open API authentication failed");
        this.reason = reason;
    }

    public static OpenApiAuthenticationException rejected(Reason reason) {
        return new OpenApiAuthenticationException(reason);
    }

    public Reason reason() {
        return reason;
    }

    public enum Reason {
        MALFORMED,
        TIMESTAMP_OUT_OF_WINDOW,
        CLIENT_UNAVAILABLE,
        SECRET_UNAVAILABLE,
        SIGNATURE_MISMATCH,
        SOURCE_IP_DENIED,
        REPLAY,
        DEPENDENCY_UNAVAILABLE
    }
}
