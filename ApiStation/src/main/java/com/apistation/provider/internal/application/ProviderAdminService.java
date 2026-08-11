package com.apistation.provider.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.provider.api.ProviderErrorCode;
import com.apistation.provider.internal.domain.ProviderRecord;
import com.apistation.provider.internal.domain.ProviderRecordRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class ProviderAdminService {

    private final ProviderRecordRepository repository;
    private final SmsProviderRegistry providerRegistry;

    public ProviderAdminService(
            ProviderRecordRepository repository,
            SmsProviderRegistry providerRegistry) {
        this.repository = repository;
        this.providerRegistry = providerRegistry;
    }

    @Transactional(readOnly = true)
    public ProviderAdminSnapshot list() {
        return snapshot(repository.findAllOrdered());
    }

    @Transactional
    public ProviderAdminSnapshot changeStatus(ProviderStatusChangeCommand command) {
        if (command == null) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_STATUS_CHANGE);
        }
        String providerCode = providerCode(command.providerCode());
        String targetStatus = targetStatus(command.status());
        requireReason(command.reason());

        List<ProviderRecord> providers = repository.findAllForUpdate();
        ProviderRecord target = providers.stream()
                .filter(provider -> provider.providerCode().equals(providerCode))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ProviderErrorCode.PROVIDER_NOT_FOUND));
        if (target.version() != command.version()) {
            throw new BusinessException(ProviderErrorCode.PROVIDER_STATUS_CONFLICT);
        }
        if ("ACTIVE".equals(targetStatus)
                && (!providerRegistry.providerCodes().contains(providerCode)
                || !target.isCompatibleWithAdapter(providerCode))) {
            throw new BusinessException(ProviderErrorCode.PROVIDER_NOT_AVAILABLE);
        }

        if ("ACTIVE".equals(targetStatus)) {
            target.activate();
        } else {
            target.enterMaintenance();
        }
        repository.flush();
        return snapshot(providers);
    }

    private ProviderAdminSnapshot snapshot(List<ProviderRecord> records) {
        Set<String> runtimeCodes = providerRegistry.providerCodes();
        List<ProviderRecord> active = records.stream()
                .filter(ProviderRecord::isActive)
                .toList();
        String activeCode = active.size() == 1 ? active.getFirst().providerCode() : null;
        List<ProviderAdminItem> items = records.stream()
                .map(provider -> new ProviderAdminItem(
                        provider.id(),
                        provider.providerCode(),
                        provider.providerName(),
                        provider.providerType(),
                        provider.priority(),
                        provider.status(),
                        provider.healthStatus(),
                        runtimeCodes.contains(provider.providerCode())
                                && provider.isCompatibleWithAdapter(provider.providerCode()),
                        provider.isActive(),
                        provider.version(),
                        provider.createdAt(),
                        provider.updatedAt()))
                .toList();
        return new ProviderAdminSnapshot(activeCode, active.isEmpty(), items);
    }

    private static String providerCode(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_STATUS_CHANGE);
        }
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9][A-Z0-9_-]{0,63}")) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_STATUS_CHANGE);
        }
        return normalized;
    }

    private static String targetStatus(String value) {
        String normalized = value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(normalized) && !"MAINTENANCE".equals(normalized)) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_STATUS_CHANGE);
        }
        return normalized;
    }

    private static void requireReason(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_STATUS_CHANGE);
        }
        String normalized = value.strip();
        if (normalized.length() < 3 || normalized.length() > 255
                || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT)) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_STATUS_CHANGE);
        }
    }
}
