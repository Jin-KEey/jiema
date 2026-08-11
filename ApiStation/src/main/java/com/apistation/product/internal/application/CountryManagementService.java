package com.apistation.product.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.CountryStatus;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.internal.domain.Country;
import com.apistation.product.internal.domain.CountryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class CountryManagementService {

    public static final String COUNTRY_CREATE = "COUNTRY_CREATE";
    public static final String COUNTRY_UPDATE = "COUNTRY_UPDATE";
    public static final String COUNTRY_STATUS_CHANGE = "COUNTRY_STATUS_CHANGE";
    public static final String COUNTRY_DELETE = "COUNTRY_DELETE";
    public static final String COUNTRY_RESTORE = "COUNTRY_RESTORE";
    public static final String COUNTRY_PURGE = "COUNTRY_PURGE";

    private static final Logger log = LoggerFactory.getLogger(CountryManagementService.class);
    private static final String TARGET_TYPE = "COUNTRY";

    private final CountryRepository countryRepository;
    private final ProductOperationAudit operationAudit;

    public CountryManagementService(
            CountryRepository countryRepository,
            ProductOperationAudit operationAudit) {
        this.countryRepository = countryRepository;
        this.operationAudit = operationAudit;
    }

    @Transactional
    public CountryItem create(CreateCountryCommand command) {
        String countryCode = normalizeCode(command.countryCode());
        if (countryRepository.existsByCountryCode(countryCode)) {
            auditFailure(
                    COUNTRY_CREATE,
                    countryCode,
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId(),
                    Map.of("countryCode", countryCode),
                    ProductErrorCode.COUNTRY_CODE_ALREADY_EXISTS);
            throw new BusinessException(ProductErrorCode.COUNTRY_CODE_ALREADY_EXISTS);
        }
        Country country = Country.create(
                countryCode,
                command.dialCode(),
                command.nameCn(),
                command.nameEn(),
                command.iconUrl(),
                command.sortNo(),
                Objects.requireNonNullElse(command.status(), CountryStatus.ACTIVE));
        try {
            countryRepository.save(country);
        } catch (DataIntegrityViolationException exception) {
            auditFailure(
                    COUNTRY_CREATE,
                    countryCode,
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId(),
                    Map.of("countryCode", countryCode),
                    ProductErrorCode.COUNTRY_CODE_ALREADY_EXISTS);
            throw new BusinessException(ProductErrorCode.COUNTRY_CODE_ALREADY_EXISTS);
        }
        recordSuccess(
                COUNTRY_CREATE,
                country.id().toString(),
                command.operatorId(),
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "countryCode", country.countryCode(),
                        "nameCn", country.nameCn(),
                        "currentStatus", country.status().name()));
        log.info("country_created operator_id={} country_id={} country_code={}",
                command.operatorId(), country.id(), country.countryCode());
        return CountryItem.from(country);
    }

    @Transactional
    public CountryItem update(UpdateCountryCommand command) {
        Country country = findForWrite(
                command.countryId(),
                COUNTRY_UPDATE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        verifyVersion(
                country,
                command.version(),
                COUNTRY_UPDATE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        String countryCode = normalizeCode(command.countryCode());
        if (!country.countryCode().equals(countryCode) && countryRepository.existsByCountryCode(countryCode)) {
            auditFailure(
                    COUNTRY_UPDATE,
                    command.countryId().toString(),
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId(),
                    Map.of("countryCode", countryCode, "reason", command.reason()),
                    ProductErrorCode.COUNTRY_CODE_ALREADY_EXISTS);
            throw new BusinessException(ProductErrorCode.COUNTRY_CODE_ALREADY_EXISTS);
        }
        String changedFields = changedFields(country, command, countryCode);
        country.update(
                countryCode,
                command.dialCode(),
                command.nameCn(),
                command.nameEn(),
                command.iconUrl(),
                command.sortNo());
        try {
            countryRepository.save(country);
        } catch (DataIntegrityViolationException exception) {
            auditFailure(
                    COUNTRY_UPDATE,
                    command.countryId().toString(),
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId(),
                    Map.of("countryCode", countryCode, "reason", command.reason()),
                    ProductErrorCode.COUNTRY_CODE_ALREADY_EXISTS);
            throw new BusinessException(ProductErrorCode.COUNTRY_CODE_ALREADY_EXISTS);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(
                    country,
                    COUNTRY_UPDATE,
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId());
        }
        recordSuccess(
                COUNTRY_UPDATE,
                country.id().toString(),
                command.operatorId(),
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "countryCode", country.countryCode(),
                        "nameCn", country.nameCn(),
                        "changedFields", changedFields,
                        "reason", command.reason()));
        log.info("country_updated operator_id={} country_id={} changed_fields={}",
                command.operatorId(), country.id(), changedFields);
        return CountryItem.from(country);
    }

    @Transactional
    public CountryItem changeStatus(ChangeCountryStatusCommand command) {
        Country country = findForWrite(
                command.countryId(),
                COUNTRY_STATUS_CHANGE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        verifyVersion(
                country,
                command.version(),
                COUNTRY_STATUS_CHANGE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        CountryStatus previousStatus = country.status();
        if (previousStatus == command.targetStatus()) {
            Map<String, String> details = new LinkedHashMap<>();
            details.put("countryCode", country.countryCode());
            details.put("previousStatus", previousStatus.name());
            details.put("requestedStatus", command.targetStatus().name());
            details.put("reason", command.reason());
            auditFailure(
                    COUNTRY_STATUS_CHANGE,
                    country.id().toString(),
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId(),
                    details,
                    ProductErrorCode.INVALID_COUNTRY_STATUS_TRANSITION);
            throw new BusinessException(ProductErrorCode.INVALID_COUNTRY_STATUS_TRANSITION);
        }
        country.changeStatus(command.targetStatus());
        try {
            countryRepository.save(country);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(
                    country,
                    COUNTRY_STATUS_CHANGE,
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId());
        }
        recordSuccess(
                COUNTRY_STATUS_CHANGE,
                country.id().toString(),
                command.operatorId(),
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "countryCode", country.countryCode(),
                        "previousStatus", previousStatus.name(),
                        "currentStatus", country.status().name(),
                        "reason", command.reason()));
        log.info("country_status_changed operator_id={} country_id={} from_status={} to_status={}",
                command.operatorId(), country.id(), previousStatus, country.status());
        return CountryItem.from(country);
    }

    @Transactional
    public void delete(DeleteCountryCommand command) {
        Country country = findForWrite(
                command.countryId(),
                COUNTRY_DELETE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        verifyVersion(
                country,
                command.version(),
                COUNTRY_DELETE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        CountryStatus previousStatus = country.status();
        country.softDelete();
        try {
            countryRepository.save(country);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(
                    country,
                    COUNTRY_DELETE,
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId());
        }
        recordSuccess(
                COUNTRY_DELETE,
                country.id().toString(),
                command.operatorId(),
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "countryCode", country.countryCode(),
                        "previousStatus", previousStatus.name(),
                        "reason", command.reason()));
        log.info("country_deleted operator_id={} country_id={} country_code={}",
                command.operatorId(), country.id(), country.countryCode());
    }

    @Transactional
    public CountryItem restore(RestoreCountryCommand command) {
        Country country = countryRepository.findByIdIncludingDeleted(command.countryId())
                .orElseThrow(() -> new BusinessException(ProductErrorCode.COUNTRY_NOT_FOUND));
        verifyVersion(country, command.version(), COUNTRY_RESTORE,
                command.operatorId(), command.clientIp(), command.traceId());
        country.restore();
        try {
            countryRepository.save(country);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(country, COUNTRY_RESTORE,
                    command.operatorId(), command.clientIp(), command.traceId());
        }
        recordSuccess(COUNTRY_RESTORE, country.id().toString(), command.operatorId(),
                command.clientIp(), command.traceId(), Map.of(
                        "countryCode", country.countryCode(),
                        "currentStatus", country.status().name(),
                        "reason", command.reason()));
        log.info("country_restored operator_id={} country_id={} country_code={}",
                command.operatorId(), country.id(), country.countryCode());
        return CountryItem.from(country);
    }

    @Transactional
    public void purge(PurgeCountryCommand command) {
        Country country = countryRepository.findByIdIncludingDeleted(command.countryId())
                .orElseThrow(() -> new BusinessException(ProductErrorCode.COUNTRY_NOT_FOUND));
        verifyVersion(country, command.version(), COUNTRY_PURGE,
                command.operatorId(), command.clientIp(), command.traceId());
        if (countryRepository.hasSkuReferences(country.id())) {
            auditFailure(COUNTRY_PURGE, country.id().toString(), command.operatorId(),
                    command.clientIp(), command.traceId(), Map.of(
                            "countryCode", country.countryCode(),
                            "reason", command.reason()), ProductErrorCode.COUNTRY_IN_USE);
            throw new BusinessException(ProductErrorCode.COUNTRY_IN_USE);
        }
        try {
            countryRepository.deletePermanently(country);
        } catch (DataIntegrityViolationException exception) {
            auditFailure(COUNTRY_PURGE, country.id().toString(), command.operatorId(),
                    command.clientIp(), command.traceId(), Map.of(
                            "countryCode", country.countryCode(),
                            "reason", command.reason()), ProductErrorCode.COUNTRY_IN_USE);
            throw new BusinessException(ProductErrorCode.COUNTRY_IN_USE);
        }
        recordSuccess(COUNTRY_PURGE, country.id().toString(), command.operatorId(),
                command.clientIp(), command.traceId(), Map.of(
                        "countryCode", country.countryCode(),
                        "reason", command.reason()));
        log.info("country_purged operator_id={} country_id={} country_code={}",
                command.operatorId(), country.id(), country.countryCode());
    }

    private Country findForWrite(
            Long countryId,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        Country country = countryRepository.findById(countryId).orElse(null);
        if (country == null) {
            auditFailure(
                    operation,
                    countryId.toString(),
                    operatorId,
                    clientIp,
                    traceId,
                    Map.of(),
                    ProductErrorCode.COUNTRY_NOT_FOUND);
            throw new BusinessException(ProductErrorCode.COUNTRY_NOT_FOUND);
        }
        return country;
    }

    private void verifyVersion(
            Country country,
            long requestedVersion,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        if (country.version() != requestedVersion) {
            throw optimisticConflict(country, operation, operatorId, clientIp, traceId);
        }
    }

    private BusinessException optimisticConflict(
            Country country,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        auditFailure(
                operation,
                country.id().toString(),
                operatorId,
                clientIp,
                traceId,
                Map.of("countryCode", country.countryCode()),
                ProductErrorCode.COUNTRY_STATE_CONFLICT);
        return new BusinessException(ProductErrorCode.COUNTRY_STATE_CONFLICT);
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

    private static String changedFields(
            Country country,
            UpdateCountryCommand command,
            String normalizedCountryCode) {
        List<String> fields = new ArrayList<>();
        addChanged(fields, "countryCode", country.countryCode(), normalizedCountryCode);
        addChanged(fields, "dialCode", country.dialCode(), normalizeOptional(command.dialCode()));
        addChanged(fields, "nameCn", country.nameCn(), command.nameCn().strip());
        addChanged(fields, "nameEn", country.nameEn(), normalizeOptional(command.nameEn()));
        addChanged(fields, "iconUrl", country.iconUrl(), normalizeOptional(command.iconUrl()));
        if (country.sortNo() != command.sortNo()) {
            fields.add("sortNo");
        }
        return String.join(",", fields);
    }

    private static void addChanged(List<String> fields, String field, Object previous, Object current) {
        if (!Objects.equals(previous, current)) {
            fields.add(field);
        }
    }

    private static String normalizeCode(String value) {
        return value.strip().toUpperCase(Locale.ROOT);
    }

    private static String normalizeOptional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
