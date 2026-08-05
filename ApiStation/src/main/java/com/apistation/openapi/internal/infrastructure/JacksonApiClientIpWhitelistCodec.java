package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.ApiClientIpWhitelist;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelistCodec;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

@Component
class JacksonApiClientIpWhitelistCodec implements ApiClientIpWhitelistCodec {

    private final ObjectMapper objectMapper;

    JacksonApiClientIpWhitelistCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String encode(ApiClientIpWhitelist whitelist) {
        try {
            return objectMapper.writeValueAsString(whitelist.entries());
        } catch (JacksonException exception) {
            throw new IllegalStateException("API client IP whitelist cannot be encoded", exception);
        }
    }

    @Override
    public ApiClientIpWhitelist decode(String storedJson) {
        if (storedJson == null || storedJson.isBlank()) {
            return ApiClientIpWhitelist.allowAll();
        }
        try {
            List<?> stored = objectMapper.readValue(storedJson, List.class);
            List<String> entries = new ArrayList<>(stored.size());
            for (Object item : stored) {
                if (!(item instanceof String value)) {
                    throw new IllegalStateException("API client IP whitelist contains an invalid value");
                }
                entries.add(value);
            }
            return ApiClientIpWhitelist.of(entries);
        } catch (JacksonException | IllegalArgumentException exception) {
            throw new IllegalStateException("API client IP whitelist is invalid", exception);
        }
    }
}
