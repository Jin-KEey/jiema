package com.apistation.risk.internal.application;

public final class RiskCounterUnavailableException extends RuntimeException {

    public RiskCounterUnavailableException(Throwable cause) {
        super("Risk counter is unavailable", cause);
    }
}
