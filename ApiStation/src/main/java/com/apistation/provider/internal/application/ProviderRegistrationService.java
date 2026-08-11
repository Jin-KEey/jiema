package com.apistation.provider.internal.application;

import com.apistation.provider.internal.domain.ProviderRecord;
import com.apistation.provider.internal.domain.ProviderRecordRepository;
import com.apistation.provider.internal.domain.ProviderProductMapping;
import com.apistation.provider.internal.domain.ProviderProductMappingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/** Resolves the database identity of the selected adapter without exposing provider rows. */
@Service
public class ProviderRegistrationService {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final ProviderRecordRepository repository;
    private final ProviderProductMappingRepository mappingRepository;
    private final Object mockRegistrationMonitor = new Object();

    public ProviderRegistrationService(
            ProviderRecordRepository repository,
            ProviderProductMappingRepository mappingRepository) {
        this.repository = repository;
        this.mappingRepository = mappingRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public synchronized Long requireActive(String providerCode) {
        ProviderRecord provider = repository.findByProviderCode(providerCode).orElse(null);
        if (provider == null && "MOCK".equals(providerCode)) {
            provider = repository.save(ProviderRecord.mock(
                    providerCode, LocalDateTime.now(BUSINESS_ZONE)));
        }
        if (provider == null || !provider.isUsableByAdapter(providerCode)) {
            throw new IllegalStateException("configured SMS provider is not active");
        }
        return provider.id();
    }

    public ProviderSelection requireForOrder(Long assignedProviderId) {
        return requireForOrder(assignedProviderId, null);
    }

    public ProviderSelection requireForOrder(Long assignedProviderId, Long productSkuId) {
        if (assignedProviderId != null) {
            ProviderRecord assigned = repository.findById(assignedProviderId)
                    .orElseThrow(() -> new IllegalStateException("assigned SMS provider is missing"));
            requireCompatible(assigned);
            return new ProviderSelection(assigned.id(), assigned.providerCode());
        }

        if (productSkuId != null) {
            return selectForSku(productSkuId);
        }

        List<ProviderRecord> providers = repository.findAllOrdered();
        if (providers.isEmpty()) {
            return requireMockForDevelopment();
        }
        return selectActive(providers);
    }

    private ProviderSelection selectForSku(Long productSkuId) {
        if (productSkuId <= 0) {
            throw new IllegalArgumentException("productSkuId must be positive");
        }
        List<ProviderRecord> eligible = mappingRepository.findActiveBySku(productSkuId).stream()
                .map(ProviderProductMapping::providerId)
                .distinct()
                .map(providerId -> repository.findById(providerId).orElse(null))
                .filter(provider -> provider != null && provider.isActive())
                .toList();
        if (eligible.size() != 1) {
            throw new IllegalStateException(
                    "exactly one active provider mapping is required for the SKU");
        }
        ProviderRecord selected = eligible.getFirst();
        requireCompatible(selected);
        return new ProviderSelection(selected.id(), selected.providerCode());
    }

    private ProviderSelection requireMockForDevelopment() {
        synchronized (mockRegistrationMonitor) {
            List<ProviderRecord> providers = repository.findAllOrdered();
            if (providers.isEmpty()) {
                ProviderRecord mock = repository.save(ProviderRecord.mock(
                        "MOCK", LocalDateTime.now(BUSINESS_ZONE)));
                return new ProviderSelection(mock.id(), mock.providerCode());
            }
            return selectActive(providers);
        }
    }

    private static ProviderSelection selectActive(List<ProviderRecord> providers) {
        List<ProviderRecord> active = providers.stream()
                .filter(ProviderRecord::isActive)
                .toList();
        if (active.size() != 1) {
            throw new IllegalStateException("exactly one SMS provider must be selected for new orders");
        }
        ProviderRecord selected = active.getFirst();
        requireCompatible(selected);
        return new ProviderSelection(selected.id(), selected.providerCode());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Long requireRegistered(String providerCode) {
        ProviderRecord provider = repository.findByProviderCode(providerCode)
                .orElseThrow(() -> new IllegalStateException("configured SMS provider is missing"));
        if (!provider.isCompatibleWithAdapter(providerCode)) {
            throw new IllegalStateException("configured SMS provider is incompatible with adapter");
        }
        return provider.id();
    }

    private static void requireCompatible(ProviderRecord provider) {
        if (!provider.isCompatibleWithAdapter(provider.providerCode())) {
            throw new IllegalStateException("configured SMS provider is incompatible with adapter");
        }
    }
}
