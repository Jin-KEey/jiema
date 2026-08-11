package com.apistation.provider.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.ProductSkuIdentityReader;
import com.apistation.product.api.ProductSkuTypeReader;
import com.apistation.product.api.ProductType;
import com.apistation.provider.api.ProviderCatalogCountry;
import com.apistation.provider.api.ProviderCatalogReader;
import com.apistation.provider.api.ProviderCatalogServiceItem;
import com.apistation.provider.api.ProviderErrorCode;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.internal.domain.ProviderProductMapping;
import com.apistation.provider.internal.domain.ProviderProductMappingRepository;
import com.apistation.provider.internal.domain.ProviderRecord;
import com.apistation.provider.internal.domain.ProviderRecordRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class ProviderMappingManagementService {

    private static final String OPERATOR_TYPE = "ADMIN";
    private static final String MODULE = "PRODUCT";

    private final ProviderProductMappingRepository mappingRepository;
    private final ProviderRecordRepository providerRepository;
    private final ProductSkuIdentityReader productSkuIdentityReader;
    private final ProductSkuTypeReader productSkuTypeReader;
    private final OperationAuditWriter auditWriter;
    private final ObjectProvider<ProviderCatalogReader> catalogReaders;

    public ProviderMappingManagementService(
            ProviderProductMappingRepository mappingRepository,
            ProviderRecordRepository providerRepository,
            ProductSkuIdentityReader productSkuIdentityReader,
            ProductSkuTypeReader productSkuTypeReader,
            OperationAuditWriter auditWriter,
            ObjectProvider<ProviderCatalogReader> catalogReaders) {
        this.mappingRepository = mappingRepository;
        this.providerRepository = providerRepository;
        this.productSkuIdentityReader = productSkuIdentityReader;
        this.productSkuTypeReader = productSkuTypeReader;
        this.auditWriter = auditWriter;
        this.catalogReaders = catalogReaders;
    }

    @Transactional(readOnly = true)
    public List<ProviderMappingItem> list(Long productSkuId) {
        requireSku(productSkuId);
        return mappingRepository.findByProductSkuId(productSkuId).stream()
                .map(this::item)
                .toList();
    }

    @Transactional
    public ProviderMappingItem create(CreateProviderMappingCommand command) {
        requireOperator(command.operatorId());
        Long skuId = requireSku(command.productSkuId());
        String providerCode = normalizeCode(command.providerCode());
        ProviderRecord provider = requireProvider(providerCode);
        validateProviderProductType(skuId, providerCode);
        String externalCode = normalizeExternalCode(
                command.externalProductCode(), providerCode);
        String externalUid = normalizeExternalUid(command.externalProductUid(), providerCode);
        String currency = normalizeCurrency(command.currency());
        String status = normalizeStatus(command.status());
        String reason = requireReason(command.reason());
        validateUnique(provider.id(), skuId, externalCode, null, command);
        validateActive(skuId, status, null);
        ProviderProductMapping mapping;
        try {
            mapping = ProviderProductMapping.create(
                    provider.id(), skuId, externalCode, externalUid, normalizeCost(command.providerCost()),
                    currency, command.routePriority(), status);
            mappingRepository.save(mapping);
        } catch (DataIntegrityViolationException | IllegalArgumentException exception) {
            auditFailure("PROVIDER_MAPPING_CREATE", skuId.toString(), command, reason,
                    ProviderErrorCode.INVALID_PROVIDER_MAPPING);
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        auditSuccess("PROVIDER_MAPPING_CREATE", mapping.id().toString(), command.operatorId(),
                command.clientIp(), command.traceId(), details(mapping, reason));
        return item(mapping);
    }

    @Transactional
    public ProviderMappingItem update(UpdateProviderMappingCommand command) {
        requireOperator(command.operatorId());
        Long skuId = requireSku(command.productSkuId());
        String reason = requireReason(command.reason());
        ProviderProductMapping mapping = requireMapping(skuId, command.mappingId());
        if (mapping.version() != command.version()) {
            auditFailure("PROVIDER_MAPPING_UPDATE", mapping.id().toString(), command, reason,
                    ProviderErrorCode.PROVIDER_MAPPING_STATE_CONFLICT);
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_STATE_CONFLICT);
        }
        String externalCode = normalizeExternalCode(
                command.externalProductCode(), providerCode(mapping.providerId()));
        validateProviderProductType(skuId, providerCode(mapping.providerId()));
        String externalUid = normalizeExternalUid(
                command.externalProductUid(), providerCode(mapping.providerId()));
        String currency = normalizeCurrency(command.currency());
        String status = normalizeStatus(command.status());
        validateUnique(mapping.providerId(), skuId, externalCode, mapping.id(), command);
        validateActive(skuId, status, mapping.id());
        try {
            mapping.update(externalCode, externalUid, normalizeCost(command.providerCost()), currency,
                    command.routePriority(), status);
            mappingRepository.save(mapping);
        } catch (ObjectOptimisticLockingFailureException exception) {
            auditFailure("PROVIDER_MAPPING_UPDATE", mapping.id().toString(), command, reason,
                    ProviderErrorCode.PROVIDER_MAPPING_STATE_CONFLICT);
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_STATE_CONFLICT);
        } catch (DataIntegrityViolationException exception) {
            auditFailure("PROVIDER_MAPPING_UPDATE", mapping.id().toString(), command, reason,
                    ProviderErrorCode.PROVIDER_MAPPING_DUPLICATE);
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_DUPLICATE);
        } catch (IllegalArgumentException exception) {
            auditFailure("PROVIDER_MAPPING_UPDATE", mapping.id().toString(), command, reason,
                    ProviderErrorCode.INVALID_PROVIDER_MAPPING);
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        auditSuccess("PROVIDER_MAPPING_UPDATE", mapping.id().toString(), command.operatorId(),
                command.clientIp(), command.traceId(), details(mapping, reason));
        return item(mapping);
    }

    @Transactional
    public ProviderMappingItem changeStatus(ChangeProviderMappingStatusCommand command) {
        requireOperator(command.operatorId());
        Long skuId = requireSku(command.productSkuId());
        String reason = requireReason(command.reason());
        ProviderProductMapping mapping = requireMapping(skuId, command.mappingId());
        if (mapping.version() != command.version()) {
            auditFailure("PROVIDER_MAPPING_STATUS_CHANGE", mapping.id().toString(), command, reason,
                    ProviderErrorCode.PROVIDER_MAPPING_STATE_CONFLICT);
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_STATE_CONFLICT);
        }
        String status = normalizeStatus(command.status());
        validateActive(skuId, status, mapping.id());
        mapping.changeStatus(status);
        try {
            mappingRepository.save(mapping);
        } catch (ObjectOptimisticLockingFailureException exception) {
            auditFailure("PROVIDER_MAPPING_STATUS_CHANGE", mapping.id().toString(), command, reason,
                    ProviderErrorCode.PROVIDER_MAPPING_STATE_CONFLICT);
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_STATE_CONFLICT);
        } catch (DataIntegrityViolationException exception) {
            auditFailure("PROVIDER_MAPPING_STATUS_CHANGE", mapping.id().toString(), command, reason,
                    ProviderErrorCode.PROVIDER_MAPPING_DUPLICATE);
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_DUPLICATE);
        }
        auditSuccess("PROVIDER_MAPPING_STATUS_CHANGE", mapping.id().toString(), command.operatorId(),
                command.clientIp(), command.traceId(), Map.of(
                        "providerCode", providerCode(mapping.providerId()),
                        "skuId", skuId.toString(),
                        "status", status,
                        "reason", reason));
        return item(mapping);
    }

    public List<ProviderCatalogCountry> catalogCountries(String providerCode) {
        try {
            return reader(providerCode).catalogCountries();
        } catch (SmsProviderException exception) {
            throw new BusinessException(ProviderErrorCode.PROVIDER_CATALOG_UNAVAILABLE);
        }
    }

    public List<ProviderCatalogServiceItem> catalogServices(
            String providerCode, String country, String service, String language) {
        if (country == null || country.isBlank()) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        try {
            return reader(providerCode).catalogServices(country.strip(),
                    service == null ? "" : service.strip(),
                    language == null || language.isBlank() ? "zh" : language.strip());
        } catch (SmsProviderException exception) {
            throw new BusinessException(ProviderErrorCode.PROVIDER_CATALOG_UNAVAILABLE);
        }
    }

    private ProviderCatalogReader reader(String providerCode) {
        String normalized = normalizeCode(providerCode);
        return catalogReaders.orderedStream()
                .filter(reader -> normalized.equals(reader.providerCode()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ProviderErrorCode.PROVIDER_CATALOG_UNAVAILABLE));
    }

    private Long requireSku(Long skuId) {
        if (skuId == null || skuId <= 0
                || productSkuIdentityReader.findById(skuId).isEmpty()) {
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_SKU_NOT_FOUND);
        }
        return skuId;
    }

    private ProviderRecord requireProvider(String code) {
        return providerRepository.findByProviderCode(code)
                .orElseThrow(() -> new BusinessException(ProviderErrorCode.PROVIDER_NOT_FOUND));
    }

    private void validateProviderProductType(Long skuId, String providerCode) {
        if (!"HAOZHUMA".equals(providerCode)) {
            return;
        }
        ProductType type = productSkuTypeReader.findProductTypeById(skuId)
                .orElseThrow(() -> new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_SKU_NOT_FOUND));
        if (type != ProductType.VERIFICATION_CODE) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
    }

    private ProviderProductMapping requireMapping(Long skuId, Long mappingId) {
        if (mappingId == null || mappingId <= 0) {
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_NOT_FOUND);
        }
        ProviderProductMapping mapping = mappingRepository.findById(mappingId)
                .orElseThrow(() -> new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_NOT_FOUND));
        if (!skuId.equals(mapping.productSkuId())) {
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_NOT_FOUND);
        }
        return mapping;
    }

    private void validateUnique(
            Long providerId,
            Long skuId,
            String externalCode,
            Long excludingId,
            Object command) {
        if (mappingRepository.existsByProviderSkuAndExternalCode(
                providerId, skuId, externalCode, excludingId)) {
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_DUPLICATE);
        }
    }

    private void validateActive(
            Long skuId,
            String status,
            Long excludingId) {
        if ("ACTIVE".equals(status)
                && mappingRepository.findActiveBySku(skuId).stream()
                .anyMatch(mapping -> !mapping.id().equals(excludingId))) {
            throw new BusinessException(ProviderErrorCode.PROVIDER_MAPPING_DUPLICATE);
        }
    }

    private ProviderMappingItem item(ProviderProductMapping mapping) {
        ProviderRecord provider = providerRepository.findById(mapping.providerId())
                .orElseThrow(() -> new BusinessException(ProviderErrorCode.PROVIDER_NOT_FOUND));
        return new ProviderMappingItem(
                mapping.id(), mapping.providerId(), provider.providerCode(), provider.providerName(),
                mapping.productSkuId(), mapping.externalProductCode(), mapping.externalProductUid(), mapping.providerCost(),
                mapping.currency(), mapping.routePriority(), mapping.status(), mapping.version(),
                mapping.lastSyncAt(), mapping.updatedAt());
    }

    private String providerCode(Long providerId) {
        return providerRepository.findById(providerId).map(ProviderRecord::providerCode).orElse("UNKNOWN");
    }

    private static String normalizeCode(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9][A-Z0-9_-]{0,63}")) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        return normalized;
    }

    private static String normalizeExternalCode(String value, String providerCode) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        String normalized = value.strip();
        if (!normalized.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        if ("HAOZHUMA".equals(providerCode)
                && !normalized.matches("[1-9][0-9]{0,9}")) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        return normalized;
    }

    private static String normalizeExternalUid(String value, String providerCode) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (!"HAOZHUMA".equals(providerCode)) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        String normalized = value.strip();
        if (!normalized.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        return normalized;
    }

    private static BigDecimal normalizeCost(BigDecimal value) {
        try {
            if (value == null || value.signum() < 0 || value.scale() > 4
                    || value.precision() - value.scale() > 15) {
                throw new IllegalArgumentException();
            }
            return value.setScale(4);
        } catch (RuntimeException exception) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
    }

    private static String normalizeCurrency(String value) {
        if (value == null || !value.strip().matches("[A-Za-z]{3}")) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        return value.strip().toUpperCase(Locale.ROOT);
    }

    private static String normalizeStatus(String value) {
        String normalized = value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(normalized) && !"INACTIVE".equals(normalized)) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        return normalized;
    }

    private static String requireReason(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 255) {
            throw new BusinessException(ProviderErrorCode.INVALID_PROVIDER_MAPPING);
        }
        return value.strip();
    }

    private static void requireOperator(Long operatorId) {
        if (operatorId == null || operatorId <= 0) {
            throw new IllegalArgumentException("operatorId must be positive");
        }
    }

    private static Map<String, String> details(ProviderProductMapping mapping, String reason) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("providerId", mapping.providerId().toString());
        details.put("skuId", mapping.productSkuId().toString());
        details.put("externalProductCode", mapping.externalProductCode());
        if (mapping.externalProductUid() != null) {
            details.put("externalProductUid", mapping.externalProductUid());
        }
        details.put("providerCost", mapping.providerCost().toPlainString());
        details.put("currency", mapping.currency());
        details.put("status", mapping.status());
        details.put("reason", reason);
        return details;
    }

    private void auditSuccess(
            String operation, String targetId, Long operatorId, String clientIp,
            String traceId, Map<String, String> details) {
        auditWriter.recordSuccess(new OperationAuditCommand(
                operatorId, OPERATOR_TYPE, MODULE, operation, "PROVIDER_MAPPING", targetId,
                details, clientIp, traceId));
    }

    private void auditFailure(
            String operation, String targetId, Object command, String reason,
            com.apistation.common.api.error.ErrorCode errorCode) {
        Long operatorId;
        String clientIp;
        String traceId;
        if (command instanceof CreateProviderMappingCommand value) {
            operatorId = value.operatorId(); clientIp = value.clientIp(); traceId = value.traceId();
        } else if (command instanceof UpdateProviderMappingCommand value) {
            operatorId = value.operatorId(); clientIp = value.clientIp(); traceId = value.traceId();
        } else if (command instanceof ChangeProviderMappingStatusCommand value) {
            operatorId = value.operatorId(); clientIp = value.clientIp(); traceId = value.traceId();
        } else {
            throw new IllegalArgumentException("unsupported mapping command");
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("reason", reason);
        details.put("errorCode", errorCode.code());
        auditWriter.recordFailureSafely(new OperationAuditCommand(
                operatorId, OPERATOR_TYPE, MODULE, operation, "PROVIDER_MAPPING", targetId,
                details, clientIp, traceId));
    }
}
