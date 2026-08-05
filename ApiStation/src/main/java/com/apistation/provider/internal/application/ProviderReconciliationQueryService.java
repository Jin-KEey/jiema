package com.apistation.provider.internal.application;

import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.internal.domain.ProviderHistoryReader;
import com.apistation.provider.internal.domain.ProviderReconciliationRepository;
import com.apistation.provider.internal.domain.ProviderReconciliationSource;
import com.apistation.provider.internal.domain.ProviderReferenceHasher;

import java.util.List;

public class ProviderReconciliationQueryService {

    private static final String PROVIDER_CODE = "LUBAN";

    private final ProviderReconciliationRepository repository;
    private final ProviderHistoryReader historyReader;
    private final ProviderReferenceHasher referenceHasher;

    public ProviderReconciliationQueryService(
            ProviderReconciliationRepository repository,
            ProviderHistoryReader historyReader,
            ProviderReferenceHasher referenceHasher) {
        this.repository = repository;
        this.historyReader = historyReader;
        this.referenceHasher = referenceHasher;
    }

    public ProviderReconciliationReport report(String language, int page, int localLimit)
            throws SmsProviderException {
        String normalizedLanguage = normalizeLanguage(language);
        if (page < 1 || page > 1000) {
            throw new IllegalArgumentException("page must be between 1 and 1000");
        }
        if (localLimit < 1 || localLimit > 100) {
            throw new IllegalArgumentException("localLimit must be between 1 and 100");
        }
        List<ProviderReconciliationItem> local = repository.findPending(PROVIDER_CODE, localLimit)
                .stream().map(source -> item(source, "LOCAL_PENDING")).toList();
        List<ProviderReconciliationItem> history = historyReader.readPage(normalizedLanguage, page)
                .stream().map(source -> item(source, "UPSTREAM_HISTORY")).toList();
        return new ProviderReconciliationReport(local, history);
    }

    private ProviderReconciliationItem item(ProviderReconciliationSource source, String kind) {
        return new ProviderReconciliationItem(
                referenceHasher.hash(source.providerCode(), source.externalAllocationId()),
                kind,
                source.status(),
                source.cost(),
                source.currency(),
                source.hasSmsCode(),
                source.observedAt());
    }

    private static String normalizeLanguage(String value) {
        if (value == null) {
            return "en";
        }
        return switch (value.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "en" -> "en";
            case "zh" -> "zh";
            default -> throw new IllegalArgumentException("language must be en or zh");
        };
    }
}
