package com.apistation.risk.api;

public final class RiskControlUnavailableException extends RuntimeException {

    public RiskControlUnavailableException(Throwable cause) {
        super("Risk control is unavailable", cause);
    }
}
