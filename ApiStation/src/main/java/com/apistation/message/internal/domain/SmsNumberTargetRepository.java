package com.apistation.message.internal.domain;

import java.util.Optional;

public interface SmsNumberTargetRepository {

    Optional<SmsNumberTarget> findByProviderCodeAndExternalAllocationId(
            String providerCode,
            String externalAllocationId);

    Optional<SmsNumberTarget> findByIdForUpdate(Long numberId);
}
