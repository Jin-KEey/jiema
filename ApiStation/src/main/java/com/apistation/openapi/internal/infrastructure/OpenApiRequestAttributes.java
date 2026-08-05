package com.apistation.openapi.internal.infrastructure;

final class OpenApiRequestAttributes {

    static final String START_NANOS = OpenApiRequestAttributes.class.getName() + ".startNanos";
    static final String REQUEST_HASH = OpenApiRequestAttributes.class.getName() + ".requestHash";
    static final String BUSINESS_CODE = OpenApiRequestAttributes.class.getName() + ".businessCode";
    static final String BUSINESS_SUCCESS = OpenApiRequestAttributes.class.getName() + ".businessSuccess";

    private OpenApiRequestAttributes() {
    }
}
