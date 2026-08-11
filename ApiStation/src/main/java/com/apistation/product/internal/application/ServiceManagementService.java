package com.apistation.product.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.internal.domain.ServiceProject;
import com.apistation.product.internal.domain.ServiceProjectRepository;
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
public class ServiceManagementService {

    public static final String SERVICE_CREATE = "SERVICE_CREATE";
    public static final String SERVICE_UPDATE = "SERVICE_UPDATE";
    public static final String SERVICE_STATUS_CHANGE = "SERVICE_STATUS_CHANGE";
    public static final String SERVICE_DELETE = "SERVICE_DELETE";
    public static final String SERVICE_RESTORE = "SERVICE_RESTORE";
    public static final String SERVICE_PURGE = "SERVICE_PURGE";

    private static final Logger log = LoggerFactory.getLogger(ServiceManagementService.class);
    private static final String TARGET_TYPE = "SERVICE";

    private final ServiceProjectRepository serviceProjectRepository;
    private final ProductOperationAudit operationAudit;

    public ServiceManagementService(
            ServiceProjectRepository serviceProjectRepository,
            ProductOperationAudit operationAudit) {
        this.serviceProjectRepository = serviceProjectRepository;
        this.operationAudit = operationAudit;
    }

    @Transactional
    public ServiceItem create(CreateServiceCommand command) {
        String serviceCode = normalizeCode(command.serviceCode());
        if (serviceProjectRepository.existsByServiceCode(serviceCode)) {
            auditFailure(
                    SERVICE_CREATE,
                    serviceCode,
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId(),
                    Map.of("serviceCode", serviceCode),
                    ProductErrorCode.SERVICE_CODE_ALREADY_EXISTS);
            throw new BusinessException(ProductErrorCode.SERVICE_CODE_ALREADY_EXISTS);
        }
        ServiceProject serviceProject = ServiceProject.create(
                serviceCode,
                command.serviceName(),
                command.platformName(),
                command.description(),
                command.iconUrl(),
                command.sortNo(),
                Objects.requireNonNullElse(command.status(), ServiceStatus.ACTIVE));
        try {
            serviceProjectRepository.save(serviceProject);
        } catch (DataIntegrityViolationException exception) {
            auditFailure(
                    SERVICE_CREATE,
                    serviceCode,
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId(),
                    Map.of("serviceCode", serviceCode),
                    ProductErrorCode.SERVICE_CODE_ALREADY_EXISTS);
            throw new BusinessException(ProductErrorCode.SERVICE_CODE_ALREADY_EXISTS);
        }
        recordSuccess(
                SERVICE_CREATE,
                serviceProject.id().toString(),
                command.operatorId(),
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "serviceCode", serviceProject.serviceCode(),
                        "serviceName", serviceProject.serviceName(),
                        "currentStatus", serviceProject.status().name()));
        log.info("service_created operator_id={} service_id={} service_code={}",
                command.operatorId(), serviceProject.id(), serviceProject.serviceCode());
        return ServiceItem.from(serviceProject);
    }

    @Transactional
    public ServiceItem update(UpdateServiceCommand command) {
        ServiceProject serviceProject = findForWrite(
                command.serviceId(),
                SERVICE_UPDATE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        verifyVersion(
                serviceProject,
                command.version(),
                SERVICE_UPDATE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        String serviceCode = normalizeCode(command.serviceCode());
        if (!serviceProject.serviceCode().equals(serviceCode)
                && serviceProjectRepository.existsByServiceCode(serviceCode)) {
            auditFailure(
                    SERVICE_UPDATE,
                    command.serviceId().toString(),
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId(),
                    Map.of("serviceCode", serviceCode, "reason", command.reason()),
                    ProductErrorCode.SERVICE_CODE_ALREADY_EXISTS);
            throw new BusinessException(ProductErrorCode.SERVICE_CODE_ALREADY_EXISTS);
        }
        String changedFields = changedFields(serviceProject, command, serviceCode);
        serviceProject.update(
                serviceCode,
                command.serviceName(),
                command.platformName(),
                command.description(),
                command.iconUrl(),
                command.sortNo());
        try {
            serviceProjectRepository.save(serviceProject);
        } catch (DataIntegrityViolationException exception) {
            auditFailure(
                    SERVICE_UPDATE,
                    command.serviceId().toString(),
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId(),
                    Map.of("serviceCode", serviceCode, "reason", command.reason()),
                    ProductErrorCode.SERVICE_CODE_ALREADY_EXISTS);
            throw new BusinessException(ProductErrorCode.SERVICE_CODE_ALREADY_EXISTS);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(
                    serviceProject,
                    SERVICE_UPDATE,
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId());
        }
        recordSuccess(
                SERVICE_UPDATE,
                serviceProject.id().toString(),
                command.operatorId(),
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "serviceCode", serviceProject.serviceCode(),
                        "serviceName", serviceProject.serviceName(),
                        "changedFields", changedFields,
                        "reason", command.reason()));
        log.info("service_updated operator_id={} service_id={} changed_fields={}",
                command.operatorId(), serviceProject.id(), changedFields);
        return ServiceItem.from(serviceProject);
    }

    @Transactional
    public ServiceItem changeStatus(ChangeServiceStatusCommand command) {
        ServiceProject serviceProject = findForWrite(
                command.serviceId(),
                SERVICE_STATUS_CHANGE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        verifyVersion(
                serviceProject,
                command.version(),
                SERVICE_STATUS_CHANGE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        ServiceStatus previousStatus = serviceProject.status();
        if (previousStatus == command.targetStatus()) {
            Map<String, String> details = new LinkedHashMap<>();
            details.put("serviceCode", serviceProject.serviceCode());
            details.put("previousStatus", previousStatus.name());
            details.put("requestedStatus", command.targetStatus().name());
            details.put("reason", command.reason());
            auditFailure(
                    SERVICE_STATUS_CHANGE,
                    serviceProject.id().toString(),
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId(),
                    details,
                    ProductErrorCode.INVALID_SERVICE_STATUS_TRANSITION);
            throw new BusinessException(ProductErrorCode.INVALID_SERVICE_STATUS_TRANSITION);
        }
        serviceProject.changeStatus(command.targetStatus());
        try {
            serviceProjectRepository.save(serviceProject);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(
                    serviceProject,
                    SERVICE_STATUS_CHANGE,
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId());
        }
        recordSuccess(
                SERVICE_STATUS_CHANGE,
                serviceProject.id().toString(),
                command.operatorId(),
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "serviceCode", serviceProject.serviceCode(),
                        "previousStatus", previousStatus.name(),
                        "currentStatus", serviceProject.status().name(),
                        "reason", command.reason()));
        log.info("service_status_changed operator_id={} service_id={} from_status={} to_status={}",
                command.operatorId(), serviceProject.id(), previousStatus, serviceProject.status());
        return ServiceItem.from(serviceProject);
    }

    @Transactional
    public void delete(DeleteServiceCommand command) {
        ServiceProject serviceProject = findForWrite(
                command.serviceId(),
                SERVICE_DELETE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        verifyVersion(
                serviceProject,
                command.version(),
                SERVICE_DELETE,
                command.operatorId(),
                command.clientIp(),
                command.traceId());
        ServiceStatus previousStatus = serviceProject.status();
        serviceProject.softDelete();
        try {
            serviceProjectRepository.save(serviceProject);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(
                    serviceProject,
                    SERVICE_DELETE,
                    command.operatorId(),
                    command.clientIp(),
                    command.traceId());
        }
        recordSuccess(
                SERVICE_DELETE,
                serviceProject.id().toString(),
                command.operatorId(),
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "serviceCode", serviceProject.serviceCode(),
                        "previousStatus", previousStatus.name(),
                        "reason", command.reason()));
        log.info("service_deleted operator_id={} service_id={} service_code={}",
                command.operatorId(), serviceProject.id(), serviceProject.serviceCode());
    }

    @Transactional
    public ServiceItem restore(RestoreServiceCommand command) {
        ServiceProject serviceProject = serviceProjectRepository.findByIdIncludingDeleted(command.serviceId())
                .orElseThrow(() -> new BusinessException(ProductErrorCode.SERVICE_NOT_FOUND));
        verifyVersion(serviceProject, command.version(), SERVICE_RESTORE,
                command.operatorId(), command.clientIp(), command.traceId());
        serviceProject.restore();
        try {
            serviceProjectRepository.save(serviceProject);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(serviceProject, SERVICE_RESTORE,
                    command.operatorId(), command.clientIp(), command.traceId());
        }
        recordSuccess(SERVICE_RESTORE, serviceProject.id().toString(), command.operatorId(),
                command.clientIp(), command.traceId(), Map.of(
                        "serviceCode", serviceProject.serviceCode(),
                        "currentStatus", serviceProject.status().name(),
                        "reason", command.reason()));
        log.info("service_restored operator_id={} service_id={} service_code={}",
                command.operatorId(), serviceProject.id(), serviceProject.serviceCode());
        return ServiceItem.from(serviceProject);
    }

    @Transactional
    public void purge(PurgeServiceCommand command) {
        ServiceProject serviceProject = serviceProjectRepository.findByIdIncludingDeleted(command.serviceId())
                .orElseThrow(() -> new BusinessException(ProductErrorCode.SERVICE_NOT_FOUND));
        verifyVersion(serviceProject, command.version(), SERVICE_PURGE,
                command.operatorId(), command.clientIp(), command.traceId());
        if (serviceProjectRepository.hasSkuReferences(serviceProject.id())) {
            auditFailure(SERVICE_PURGE, serviceProject.id().toString(), command.operatorId(),
                    command.clientIp(), command.traceId(), Map.of(
                            "serviceCode", serviceProject.serviceCode(),
                            "reason", command.reason()), ProductErrorCode.SERVICE_IN_USE);
            throw new BusinessException(ProductErrorCode.SERVICE_IN_USE);
        }
        try {
            serviceProjectRepository.deletePermanently(serviceProject);
        } catch (DataIntegrityViolationException exception) {
            auditFailure(SERVICE_PURGE, serviceProject.id().toString(), command.operatorId(),
                    command.clientIp(), command.traceId(), Map.of(
                            "serviceCode", serviceProject.serviceCode(),
                            "reason", command.reason()), ProductErrorCode.SERVICE_IN_USE);
            throw new BusinessException(ProductErrorCode.SERVICE_IN_USE);
        }
        recordSuccess(SERVICE_PURGE, serviceProject.id().toString(), command.operatorId(),
                command.clientIp(), command.traceId(), Map.of(
                        "serviceCode", serviceProject.serviceCode(),
                        "reason", command.reason()));
        log.info("service_purged operator_id={} service_id={} service_code={}",
                command.operatorId(), serviceProject.id(), serviceProject.serviceCode());
    }

    private ServiceProject findForWrite(
            Long serviceId,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        ServiceProject serviceProject = serviceProjectRepository.findById(serviceId).orElse(null);
        if (serviceProject == null) {
            auditFailure(
                    operation,
                    serviceId.toString(),
                    operatorId,
                    clientIp,
                    traceId,
                    Map.of(),
                    ProductErrorCode.SERVICE_NOT_FOUND);
            throw new BusinessException(ProductErrorCode.SERVICE_NOT_FOUND);
        }
        return serviceProject;
    }

    private void verifyVersion(
            ServiceProject serviceProject,
            long requestedVersion,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        if (serviceProject.version() != requestedVersion) {
            throw optimisticConflict(serviceProject, operation, operatorId, clientIp, traceId);
        }
    }

    private BusinessException optimisticConflict(
            ServiceProject serviceProject,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        auditFailure(
                operation,
                serviceProject.id().toString(),
                operatorId,
                clientIp,
                traceId,
                Map.of("serviceCode", serviceProject.serviceCode()),
                ProductErrorCode.SERVICE_STATE_CONFLICT);
        return new BusinessException(ProductErrorCode.SERVICE_STATE_CONFLICT);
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
            ServiceProject serviceProject,
            UpdateServiceCommand command,
            String normalizedServiceCode) {
        List<String> fields = new ArrayList<>();
        addChanged(fields, "serviceCode", serviceProject.serviceCode(), normalizedServiceCode);
        addChanged(fields, "serviceName", serviceProject.serviceName(), command.serviceName().strip());
        addChanged(fields, "platformName", serviceProject.platformName(), normalizeOptional(command.platformName()));
        addChanged(fields, "description", serviceProject.description(), normalizeOptional(command.description()));
        addChanged(fields, "iconUrl", serviceProject.iconUrl(), normalizeOptional(command.iconUrl()));
        if (serviceProject.sortNo() != command.sortNo()) {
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
