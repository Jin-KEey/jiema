package com.apistation.product;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.internal.application.CreateServiceCommand;
import com.apistation.product.internal.application.ProductOperationAudit;
import com.apistation.product.internal.application.ServiceManagementService;
import com.apistation.product.internal.application.UpdateServiceCommand;
import com.apistation.product.internal.domain.ServiceProject;
import com.apistation.product.internal.domain.ServiceProjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ServiceManagementServiceTests {

    @Mock
    private ServiceProjectRepository serviceProjectRepository;

    @Mock
    private OperationAuditWriter operationAuditWriter;

    @Mock
    private ServiceProject serviceProject;

    private ServiceManagementService service;

    @BeforeEach
    void setUp() {
        service = new ServiceManagementService(
                serviceProjectRepository, new ProductOperationAudit(operationAuditWriter));
    }

    @Test
    void databaseUniqueRaceMapsToStableConflictAndFailureAudit() {
        CreateServiceCommand command = new CreateServiceCommand(
                "telegram", "Telegram", "Telegram", null, null, 0, ServiceStatus.ACTIVE,
                7L, "127.0.0.1", "service-race");
        when(serviceProjectRepository.existsByServiceCode("TELEGRAM")).thenReturn(false);
        when(serviceProjectRepository.save(any(ServiceProject.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate service code"));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.create(command));

        assertEquals(ProductErrorCode.SERVICE_CODE_ALREADY_EXISTS, exception.errorCode());
        ArgumentCaptor<OperationAuditCommand> auditCaptor = ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(operationAuditWriter).recordFailureSafely(auditCaptor.capture());
        assertEquals("SERVICE_CREATE", auditCaptor.getValue().operation());
        assertEquals("TELEGRAM", auditCaptor.getValue().details().get("serviceCode"));
        assertEquals(
                ProductErrorCode.SERVICE_CODE_ALREADY_EXISTS.code(),
                auditCaptor.getValue().details().get("errorCode"));
        verify(operationAuditWriter, never()).recordSuccess(any());
    }

    @Test
    void databaseOptimisticConflictMapsToStableConflictAndFailureAudit() {
        when(serviceProjectRepository.findById(11L)).thenReturn(Optional.of(serviceProject));
        when(serviceProject.id()).thenReturn(11L);
        when(serviceProject.version()).thenReturn(2L);
        when(serviceProject.serviceCode()).thenReturn("TELEGRAM");
        when(serviceProject.serviceName()).thenReturn("Telegram");
        when(serviceProject.platformName()).thenReturn("Telegram");
        when(serviceProject.description()).thenReturn(null);
        when(serviceProject.iconUrl()).thenReturn(null);
        when(serviceProject.sortNo()).thenReturn(0);
        when(serviceProjectRepository.save(serviceProject))
                .thenThrow(new ObjectOptimisticLockingFailureException(ServiceProject.class, 11L));
        UpdateServiceCommand command = new UpdateServiceCommand(
                11L, "TELEGRAM", "Telegram OTP", "Telegram", "接收验证码", null, 1, 2,
                "并发更新", 7L, "127.0.0.1", "service-optimistic-race");

        BusinessException exception = assertThrows(BusinessException.class, () -> service.update(command));

        assertEquals(ProductErrorCode.SERVICE_STATE_CONFLICT, exception.errorCode());
        ArgumentCaptor<OperationAuditCommand> auditCaptor = ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(operationAuditWriter).recordFailureSafely(auditCaptor.capture());
        assertEquals("SERVICE_UPDATE", auditCaptor.getValue().operation());
        assertEquals(
                ProductErrorCode.SERVICE_STATE_CONFLICT.code(),
                auditCaptor.getValue().details().get("errorCode"));
        verify(operationAuditWriter, never()).recordSuccess(any());
    }

    @Test
    void missingServiceMapsToNotFoundBeforePersistence() {
        when(serviceProjectRepository.findById(404L)).thenReturn(Optional.empty());
        UpdateServiceCommand command = new UpdateServiceCommand(
                404L, "UNKNOWN", "未知服务", null, null, null, 0, 0,
                "目标不存在", 7L, "127.0.0.1", "service-missing");

        BusinessException exception = assertThrows(BusinessException.class, () -> service.update(command));

        assertEquals(ProductErrorCode.SERVICE_NOT_FOUND, exception.errorCode());
        verify(serviceProjectRepository, never()).save(any());
        ArgumentCaptor<OperationAuditCommand> auditCaptor = ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(operationAuditWriter).recordFailureSafely(auditCaptor.capture());
        assertEquals("404", auditCaptor.getValue().targetId());
        assertEquals(
                ProductErrorCode.SERVICE_NOT_FOUND.code(),
                auditCaptor.getValue().details().get("errorCode"));
    }
}
