package com.apistation.product.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.CountryStatus;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.api.SkuStatus;
import com.apistation.product.api.ProductType;
import com.apistation.product.internal.domain.Country;
import com.apistation.product.internal.domain.CountryRepository;
import com.apistation.product.internal.domain.ProductSku;
import com.apistation.product.internal.domain.ProductSkuRepository;
import com.apistation.product.internal.domain.SkuDependencyImpact;
import com.apistation.product.internal.domain.ServiceProject;
import com.apistation.product.internal.domain.ServiceProjectRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class SkuManagementService {

    public static final String SKU_CREATE = "SKU_CREATE";
    public static final String SKU_UPDATE = "SKU_UPDATE";
    public static final String SKU_STATUS_CHANGE = "SKU_STATUS_CHANGE";
    public static final String SKU_DELETE = "SKU_DELETE";
    public static final String SKU_RESTORE = "SKU_RESTORE";
    public static final String SKU_PURGE = "SKU_PURGE";

    private static final Logger log = LoggerFactory.getLogger(SkuManagementService.class);
    private static final String TARGET_TYPE = "SKU";
    private static final String DEFAULT_OPERATOR_CODE = "ANY";
    private static final String DEFAULT_CURRENCY = "CNY";
    private static final int DEFAULT_VALIDITY_SECONDS = 1200;

    private final ProductSkuRepository productSkuRepository;
    private final CountryRepository countryRepository;
    private final ServiceProjectRepository serviceProjectRepository;
    private final ProductOperationAudit operationAudit;

    public SkuManagementService(
            ProductSkuRepository productSkuRepository,
            CountryRepository countryRepository,
            ServiceProjectRepository serviceProjectRepository,
            ProductOperationAudit operationAudit) {
        this.productSkuRepository = productSkuRepository;
        this.countryRepository = countryRepository;
        this.serviceProjectRepository = serviceProjectRepository;
        this.operationAudit = operationAudit;
    }

    @Transactional
    public SkuItem create(CreateSkuCommand command) {
        String skuCode = normalizeCode(command.skuCode());
        String operatorCode = normalizeOrDefault(command.operatorCode(), DEFAULT_OPERATOR_CODE);
        String currency = normalizeOrDefault(command.currency(), DEFAULT_CURRENCY);
        int validitySeconds = Objects.requireNonNullElse(command.validitySeconds(), DEFAULT_VALIDITY_SECONDS);
        SkuStatus status = Objects.requireNonNullElse(command.status(), SkuStatus.DRAFT);
        ProductType productType = Objects.requireNonNullElse(
                command.productType(), ProductType.VERIFICATION_CODE);
        String targetId = skuCode;

        verifySkuCodeAvailable(
                skuCode, null, SKU_CREATE, targetId,
                command.operatorId(), command.clientIp(), command.traceId());
        AvailableAssociations associations = requireAvailableAssociations(
                command.countryId(), command.serviceId(), SKU_CREATE, targetId, skuCode,
                command.operatorId(), command.clientIp(), command.traceId());
        verifyDimensionAvailable(
                command.countryId(), command.serviceId(), operatorCode, currency,
                false, SKU_CREATE, targetId, skuCode,
                command.operatorId(), command.clientIp(), command.traceId());

        ProductSku sku = ProductSku.create(
                skuCode,
                associations.country(),
                associations.serviceProject(),
                productType,
                operatorCode,
                command.salePrice(),
                currency,
                validitySeconds,
                command.dailyLimitPerUser(),
                command.sortNo(),
                status);
        try {
            productSkuRepository.save(sku);
        } catch (DataIntegrityViolationException exception) {
            ProductErrorCode errorCode = duplicateError(exception);
            auditFailure(
                    SKU_CREATE, targetId, command.operatorId(), command.clientIp(), command.traceId(),
                    skuDetails(skuCode, command.countryId(), command.serviceId(), operatorCode, currency),
                    errorCode);
            throw new BusinessException(errorCode);
        }
        Map<String, String> details = skuDetails(
                sku.skuCode(), sku.country().id(), sku.serviceProject().id(),
                sku.operatorCode(), sku.currency());
        details.put("salePrice", sku.salePrice().toPlainString());
        details.put("currentStatus", sku.status().name());
        recordSuccess(
                SKU_CREATE, sku.id().toString(), command.operatorId(), command.clientIp(), command.traceId(), details);
        log.info("sku_created operator_id={} sku_id={} sku_code={}",
                command.operatorId(), sku.id(), sku.skuCode());
        return SkuItem.from(sku);
    }

    @Transactional
    public SkuItem update(UpdateSkuCommand command) {
        ProductSku sku = findForWrite(
                command.skuId(), SKU_UPDATE,
                command.operatorId(), command.clientIp(), command.traceId());
        verifyVersion(
                sku, command.version(), SKU_UPDATE,
                command.operatorId(), command.clientIp(), command.traceId());
        String skuCode = normalizeCode(command.skuCode());
        String operatorCode = normalizeCode(command.operatorCode());
        String currency = normalizeCode(command.currency());
        String targetId = command.skuId().toString();

        verifySkuCodeAvailable(
                skuCode, sku, SKU_UPDATE, targetId,
                command.operatorId(), command.clientIp(), command.traceId());
        AvailableAssociations associations = requireAvailableAssociations(
                command.countryId(), command.serviceId(), SKU_UPDATE, targetId, skuCode,
                command.operatorId(), command.clientIp(), command.traceId());
        boolean dimensionUnchanged = sameDimension(
                sku, command.countryId(), command.serviceId(), operatorCode, currency);
        verifyDimensionAvailable(
                command.countryId(), command.serviceId(), operatorCode, currency,
                dimensionUnchanged, SKU_UPDATE, targetId, skuCode,
                command.operatorId(), command.clientIp(), command.traceId());

        String changedFields = changedFields(sku, command, skuCode, operatorCode, currency);
        sku.update(
                skuCode,
                associations.country(),
                associations.serviceProject(),
                Objects.requireNonNullElse(command.productType(), sku.productType()),
                operatorCode,
                command.salePrice(),
                currency,
                command.validitySeconds(),
                command.dailyLimitPerUser(),
                command.sortNo());
        try {
            productSkuRepository.save(sku);
        } catch (DataIntegrityViolationException exception) {
            ProductErrorCode errorCode = duplicateError(exception);
            Map<String, String> details = skuDetails(
                    skuCode, command.countryId(), command.serviceId(), operatorCode, currency);
            details.put("reason", command.reason());
            auditFailure(
                    SKU_UPDATE, targetId, command.operatorId(), command.clientIp(), command.traceId(),
                    details, errorCode);
            throw new BusinessException(errorCode);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(
                    sku, SKU_UPDATE,
                    command.operatorId(), command.clientIp(), command.traceId());
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("skuCode", sku.skuCode());
        details.put("changedFields", changedFields);
        details.put("salePrice", sku.salePrice().toPlainString());
        details.put("currency", sku.currency());
        details.put("reason", command.reason());
        recordSuccess(
                SKU_UPDATE, targetId, command.operatorId(), command.clientIp(), command.traceId(), details);
        log.info("sku_updated operator_id={} sku_id={} changed_fields={}",
                command.operatorId(), sku.id(), changedFields);
        return SkuItem.from(sku);
    }

    @Transactional
    public SkuItem changeStatus(ChangeSkuStatusCommand command) {
        ProductSku sku = findForWrite(
                command.skuId(), SKU_STATUS_CHANGE,
                command.operatorId(), command.clientIp(), command.traceId());
        verifyVersion(
                sku, command.version(), SKU_STATUS_CHANGE,
                command.operatorId(), command.clientIp(), command.traceId());
        SkuStatus previousStatus = sku.status();
        if (previousStatus == command.targetStatus()) {
            Map<String, String> details = new LinkedHashMap<>();
            details.put("skuCode", sku.skuCode());
            details.put("previousStatus", previousStatus.name());
            details.put("requestedStatus", command.targetStatus().name());
            details.put("reason", command.reason());
            auditFailure(
                    SKU_STATUS_CHANGE, sku.id().toString(),
                    command.operatorId(), command.clientIp(), command.traceId(), details,
                    ProductErrorCode.INVALID_SKU_STATUS_TRANSITION);
            throw new BusinessException(ProductErrorCode.INVALID_SKU_STATUS_TRANSITION);
        }
        if (command.targetStatus() == SkuStatus.ACTIVE) {
            requireAvailableAssociations(
                    sku.country().id(), sku.serviceProject().id(), SKU_STATUS_CHANGE,
                    sku.id().toString(), sku.skuCode(),
                    command.operatorId(), command.clientIp(), command.traceId());
        }
        sku.changeStatus(command.targetStatus());
        try {
            productSkuRepository.save(sku);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(
                    sku, SKU_STATUS_CHANGE,
                    command.operatorId(), command.clientIp(), command.traceId());
        }
        recordSuccess(
                SKU_STATUS_CHANGE,
                sku.id().toString(),
                command.operatorId(),
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "skuCode", sku.skuCode(),
                        "previousStatus", previousStatus.name(),
                        "currentStatus", sku.status().name(),
                        "reason", command.reason()));
        log.info("sku_status_changed operator_id={} sku_id={} from_status={} to_status={}",
                command.operatorId(), sku.id(), previousStatus, sku.status());
        return SkuItem.from(sku);
    }

    @Transactional
    public void delete(DeleteSkuCommand command) {
        ProductSku sku = findForWrite(
                command.skuId(), SKU_DELETE,
                command.operatorId(), command.clientIp(), command.traceId());
        verifyVersion(
                sku, command.version(), SKU_DELETE,
                command.operatorId(), command.clientIp(), command.traceId());
        SkuStatus previousStatus = sku.status();
        sku.softDelete();
        SkuDependencyImpact dependencyImpact = productSkuRepository.deactivateDependencies(sku.id());
        try {
            productSkuRepository.save(sku);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(
                    sku, SKU_DELETE,
                    command.operatorId(), command.clientIp(), command.traceId());
        }
        recordSuccess(
                SKU_DELETE,
                sku.id().toString(),
                command.operatorId(),
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "skuCode", sku.skuCode(),
                        "previousStatus", previousStatus.name(),
                        "reason", command.reason(),
                        "deactivatedProviderMappings", String.valueOf(dependencyImpact.providerMappings()),
                        "deactivatedRouteRules", String.valueOf(dependencyImpact.routeRules())));
        log.info("sku_deleted operator_id={} sku_id={} sku_code={}",
                command.operatorId(), sku.id(), sku.skuCode());
    }

    @Transactional
    public SkuItem restore(RestoreSkuCommand command) {
        ProductSku sku = productSkuRepository.findByIdIncludingDeleted(command.skuId())
                .orElseThrow(() -> new BusinessException(ProductErrorCode.SKU_NOT_FOUND));
        verifyVersion(sku, command.version(), SKU_RESTORE,
                command.operatorId(), command.clientIp(), command.traceId());
        sku.restore();
        try {
            productSkuRepository.save(sku);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(sku, SKU_RESTORE,
                    command.operatorId(), command.clientIp(), command.traceId());
        }
        recordSuccess(SKU_RESTORE, sku.id().toString(), command.operatorId(),
                command.clientIp(), command.traceId(), Map.of(
                        "skuCode", sku.skuCode(),
                        "currentStatus", sku.status().name(),
                        "reason", command.reason()));
        log.info("sku_restored operator_id={} sku_id={} sku_code={}",
                command.operatorId(), sku.id(), sku.skuCode());
        return SkuItem.from(sku);
    }

    @Transactional
    public void purge(PurgeSkuCommand command) {
        ProductSku sku = productSkuRepository.findByIdIncludingDeleted(command.skuId())
                .orElseThrow(() -> new BusinessException(ProductErrorCode.SKU_NOT_FOUND));
        verifyVersion(sku, command.version(), SKU_PURGE,
                command.operatorId(), command.clientIp(), command.traceId());
        if (productSkuRepository.hasOrderReferences(sku.id())) {
            auditFailure(SKU_PURGE, sku.id().toString(), command.operatorId(),
                    command.clientIp(), command.traceId(), Map.of(
                            "skuCode", sku.skuCode(),
                            "reason", command.reason()), ProductErrorCode.SKU_IN_USE);
            throw new BusinessException(ProductErrorCode.SKU_IN_USE);
        }
        try {
            SkuDependencyImpact dependencyImpact = productSkuRepository.deletePermanently(sku);
            recordSuccess(SKU_PURGE, sku.id().toString(), command.operatorId(),
                    command.clientIp(), command.traceId(), Map.of(
                            "skuCode", sku.skuCode(),
                            "reason", command.reason(),
                            "deletedProviderMappings", String.valueOf(dependencyImpact.providerMappings()),
                            "deletedRouteRules", String.valueOf(dependencyImpact.routeRules())));
        } catch (DataIntegrityViolationException exception) {
            auditFailure(SKU_PURGE, sku.id().toString(), command.operatorId(),
                    command.clientIp(), command.traceId(), Map.of(
                            "skuCode", sku.skuCode(),
                            "reason", command.reason()), ProductErrorCode.SKU_IN_USE);
            throw new BusinessException(ProductErrorCode.SKU_IN_USE);
        }
        log.info("sku_purged operator_id={} sku_id={} sku_code={}",
                command.operatorId(), sku.id(), sku.skuCode());
    }

    private ProductSku findForWrite(
            Long skuId,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        ProductSku sku = productSkuRepository.findById(skuId).orElse(null);
        if (sku == null) {
            auditFailure(
                    operation, skuId.toString(), operatorId, clientIp, traceId,
                    Map.of(), ProductErrorCode.SKU_NOT_FOUND);
            throw new BusinessException(ProductErrorCode.SKU_NOT_FOUND);
        }
        return sku;
    }

    private AvailableAssociations requireAvailableAssociations(
            Long countryId,
            Long serviceId,
            String operation,
            String targetId,
            String skuCode,
            Long operatorId,
            String clientIp,
            String traceId) {
        Country country = countryRepository.findById(countryId).orElse(null);
        if (country == null || country.status() != CountryStatus.ACTIVE) {
            Map<String, String> details = new LinkedHashMap<>();
            details.put("skuCode", skuCode);
            details.put("countryId", countryId.toString());
            auditFailure(
                    operation, targetId, operatorId, clientIp, traceId,
                    details, ProductErrorCode.COUNTRY_NOT_AVAILABLE);
            throw new BusinessException(ProductErrorCode.COUNTRY_NOT_AVAILABLE);
        }
        ServiceProject serviceProject = serviceProjectRepository.findById(serviceId).orElse(null);
        if (serviceProject == null || serviceProject.status() != ServiceStatus.ACTIVE) {
            Map<String, String> details = new LinkedHashMap<>();
            details.put("skuCode", skuCode);
            details.put("serviceId", serviceId.toString());
            auditFailure(
                    operation, targetId, operatorId, clientIp, traceId,
                    details, ProductErrorCode.SERVICE_NOT_AVAILABLE);
            throw new BusinessException(ProductErrorCode.SERVICE_NOT_AVAILABLE);
        }
        return new AvailableAssociations(country, serviceProject);
    }

    private void verifySkuCodeAvailable(
            String skuCode,
            ProductSku currentSku,
            String operation,
            String targetId,
            Long operatorId,
            String clientIp,
            String traceId) {
        if ((currentSku == null || !currentSku.skuCode().equals(skuCode))
                && productSkuRepository.existsBySkuCode(skuCode)) {
            auditFailure(
                    operation, targetId, operatorId, clientIp, traceId,
                    Map.of("skuCode", skuCode), ProductErrorCode.SKU_CODE_ALREADY_EXISTS);
            throw new BusinessException(ProductErrorCode.SKU_CODE_ALREADY_EXISTS);
        }
    }

    private void verifyDimensionAvailable(
            Long countryId,
            Long serviceId,
            String operatorCode,
            String currency,
            boolean dimensionUnchanged,
            String operation,
            String targetId,
            String skuCode,
            Long operatorId,
            String clientIp,
            String traceId) {
        if (!dimensionUnchanged && productSkuRepository.existsByDimension(
                countryId, serviceId, operatorCode, currency)) {
            auditFailure(
                    operation, targetId, operatorId, clientIp, traceId,
                    skuDetails(skuCode, countryId, serviceId, operatorCode, currency),
                    ProductErrorCode.SKU_DIMENSION_ALREADY_EXISTS);
            throw new BusinessException(ProductErrorCode.SKU_DIMENSION_ALREADY_EXISTS);
        }
    }

    private void verifyVersion(
            ProductSku sku,
            long requestedVersion,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        if (sku.version() != requestedVersion) {
            throw optimisticConflict(sku, operation, operatorId, clientIp, traceId);
        }
    }

    private BusinessException optimisticConflict(
            ProductSku sku,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        auditFailure(
                operation, sku.id().toString(), operatorId, clientIp, traceId,
                Map.of("skuCode", sku.skuCode()), ProductErrorCode.SKU_STATE_CONFLICT);
        return new BusinessException(ProductErrorCode.SKU_STATE_CONFLICT);
    }

    private void recordSuccess(
            String operation,
            String targetId,
            Long operatorId,
            String clientIp,
            String traceId,
            Map<String, String> details) {
        operationAudit.recordSuccess(
                TARGET_TYPE, operation, targetId, operatorId, clientIp, traceId, details);
    }

    private void auditFailure(
            String operation,
            String targetId,
            Long operatorId,
            String clientIp,
            String traceId,
            Map<String, String> details,
            ProductErrorCode errorCode) {
        operationAudit.recordFailure(
                TARGET_TYPE, operation, targetId, operatorId, clientIp, traceId, details, errorCode);
    }

    private static Map<String, String> skuDetails(
            String skuCode,
            Long countryId,
            Long serviceId,
            String operatorCode,
            String currency) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("skuCode", skuCode);
        details.put("countryId", countryId.toString());
        details.put("serviceId", serviceId.toString());
        details.put("operatorCode", operatorCode);
        details.put("currency", currency);
        return details;
    }

    private static ProductErrorCode duplicateError(DataIntegrityViolationException exception) {
        String message = exception.getMostSpecificCause().getMessage();
        if (message != null && message.toLowerCase(Locale.ROOT).contains("sku_dimension")) {
            return ProductErrorCode.SKU_DIMENSION_ALREADY_EXISTS;
        }
        return ProductErrorCode.SKU_CODE_ALREADY_EXISTS;
    }

    private static boolean sameDimension(
            ProductSku sku,
            Long countryId,
            Long serviceId,
            String operatorCode,
            String currency) {
        return sku.country().id().equals(countryId)
                && sku.serviceProject().id().equals(serviceId)
                && sku.operatorCode().equals(operatorCode)
                && sku.currency().equals(currency);
    }

    private static String changedFields(
            ProductSku sku,
            UpdateSkuCommand command,
            String skuCode,
            String operatorCode,
            String currency) {
        List<String> fields = new ArrayList<>();
        addChanged(fields, "skuCode", sku.skuCode(), skuCode);
        addChanged(fields, "countryId", sku.country().id(), command.countryId());
        addChanged(fields, "serviceId", sku.serviceProject().id(), command.serviceId());
        addChanged(fields, "productType", sku.productType(),
                Objects.requireNonNullElse(command.productType(), sku.productType()));
        addChanged(fields, "operatorCode", sku.operatorCode(), operatorCode);
        if (sku.salePrice().compareTo(normalizePrice(command.salePrice())) != 0) {
            fields.add("salePrice");
        }
        addChanged(fields, "currency", sku.currency(), currency);
        if (sku.validitySeconds() != command.validitySeconds()) {
            fields.add("validitySeconds");
        }
        addChanged(fields, "dailyLimitPerUser", sku.dailyLimitPerUser(), command.dailyLimitPerUser());
        if (sku.sortNo() != command.sortNo()) {
            fields.add("sortNo");
        }
        return String.join(",", fields);
    }

    private static void addChanged(List<String> fields, String field, Object previous, Object current) {
        if (!Objects.equals(previous, current)) {
            fields.add(field);
        }
    }

    private static BigDecimal normalizePrice(BigDecimal value) {
        return value.setScale(4, RoundingMode.UNNECESSARY);
    }

    private static String normalizeCode(String value) {
        return value.strip().toUpperCase(Locale.ROOT);
    }

    private static String normalizeOrDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : normalizeCode(value);
    }

    private record AvailableAssociations(Country country, ServiceProject serviceProject) {
    }
}
