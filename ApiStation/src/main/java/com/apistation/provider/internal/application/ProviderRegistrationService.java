package com.apistation.provider.internal.application;

import com.apistation.provider.internal.domain.ProviderRecord;
import com.apistation.provider.internal.domain.ProviderRecordRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;

/** Resolves the database identity of the selected adapter without exposing provider rows. */
@Service
public class ProviderRegistrationService {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final ProviderRecordRepository repository;

    public ProviderRegistrationService(ProviderRecordRepository repository) {
        this.repository = repository;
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
}
