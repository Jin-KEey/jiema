package com.apistation.provider.internal.domain;

import java.time.LocalDateTime;
import java.util.List;

public interface ProviderFlowCandidateRepository {

    List<ProviderFlowCandidate> findReady(LocalDateTime now, int limit);
}
