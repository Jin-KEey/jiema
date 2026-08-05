package com.apistation.provider.internal.domain;

import java.util.List;

public interface ProviderReleaseCandidateRepository {

    List<ProviderReleaseCandidate> findReady(String providerCode, int limit);
}
