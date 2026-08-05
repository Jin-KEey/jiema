package com.apistation.openapi.internal.application;

import java.util.List;

public record UpdateApiClientIpWhitelistCommand(
        Long userId,
        String clientId,
        long version,
        List<String> ipWhitelist,
        String reason,
        String clientIp,
        String traceId) {

    public UpdateApiClientIpWhitelistCommand {
        ipWhitelist = ipWhitelist == null ? null : List.copyOf(ipWhitelist);
    }
}
