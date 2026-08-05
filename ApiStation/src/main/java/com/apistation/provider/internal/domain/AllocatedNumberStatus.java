package com.apistation.provider.internal.domain;

public enum AllocatedNumberStatus {
    ALLOCATED,
    ACTIVE,
    RELEASE_REQUESTING,
    RELEASE_OUTCOME_UNKNOWN,
    RELEASE_FAILED,
    RELEASED,
    BLACKLISTED,
    EXPIRED
}
