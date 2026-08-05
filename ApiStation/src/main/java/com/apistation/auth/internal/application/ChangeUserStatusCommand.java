package com.apistation.auth.internal.application;

import java.util.Objects;

public record ChangeUserStatusCommand(
        Long operatorId,
        Long targetUserId,
        ManagedUserStatus targetStatus,
        String reason,
        String clientIp,
        String traceId) {

    public ChangeUserStatusCommand {
        Objects.requireNonNull(operatorId, "operatorId must not be null");
        Objects.requireNonNull(targetUserId, "targetUserId must not be null");
        Objects.requireNonNull(targetStatus, "targetStatus must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
    }
}
