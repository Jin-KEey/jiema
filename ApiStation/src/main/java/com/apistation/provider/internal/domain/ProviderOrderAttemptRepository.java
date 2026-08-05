package com.apistation.provider.internal.domain;

import java.util.Optional;

public interface ProviderOrderAttemptRepository {

    Optional<ProviderOrderAttempt> findFirstByOrderIdForUpdate(Long orderId);

    ProviderOrderAttempt save(ProviderOrderAttempt attempt);
}
