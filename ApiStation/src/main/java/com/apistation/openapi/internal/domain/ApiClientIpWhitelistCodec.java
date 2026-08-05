package com.apistation.openapi.internal.domain;

public interface ApiClientIpWhitelistCodec {

    String encode(ApiClientIpWhitelist whitelist);

    ApiClientIpWhitelist decode(String storedJson);
}
