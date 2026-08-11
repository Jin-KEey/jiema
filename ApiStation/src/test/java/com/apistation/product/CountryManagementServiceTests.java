package com.apistation.product;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.api.CountryStatus;
import com.apistation.product.internal.application.CountryManagementService;
import com.apistation.product.internal.application.CreateCountryCommand;
import com.apistation.product.internal.application.ProductOperationAudit;
import com.apistation.product.internal.application.UpdateCountryCommand;
import com.apistation.product.internal.domain.Country;
import com.apistation.product.internal.domain.CountryRepository;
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
class CountryManagementServiceTests {

    @Mock
    private CountryRepository countryRepository;

    @Mock
    private OperationAuditWriter operationAuditWriter;

    @Mock
    private Country country;

    private CountryManagementService service;

    @BeforeEach
    void setUp() {
        service = new CountryManagementService(
                countryRepository, new ProductOperationAudit(operationAuditWriter));
    }

    @Test
    void databaseUniqueRaceMapsToStableConflictAndFailureAudit() {
        CreateCountryCommand command = new CreateCountryCommand(
                "us", "+1", "美国", "United States", null, 0, CountryStatus.ACTIVE,
                7L, "127.0.0.1", "country-race");
        when(countryRepository.existsByCountryCode("US")).thenReturn(false);
        when(countryRepository.save(any(Country.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate country code"));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.create(command));

        assertEquals(ProductErrorCode.COUNTRY_CODE_ALREADY_EXISTS, exception.errorCode());
        ArgumentCaptor<OperationAuditCommand> auditCaptor = ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(operationAuditWriter).recordFailureSafely(auditCaptor.capture());
        assertEquals("COUNTRY_CREATE", auditCaptor.getValue().operation());
        assertEquals("US", auditCaptor.getValue().details().get("countryCode"));
        assertEquals(
                ProductErrorCode.COUNTRY_CODE_ALREADY_EXISTS.code(),
                auditCaptor.getValue().details().get("errorCode"));
        verify(operationAuditWriter, never()).recordSuccess(any());
    }

    @Test
    void databaseOptimisticConflictMapsToStableConflictAndFailureAudit() {
        when(countryRepository.findById(11L)).thenReturn(Optional.of(country));
        when(country.id()).thenReturn(11L);
        when(country.version()).thenReturn(2L);
        when(country.countryCode()).thenReturn("GB");
        when(country.dialCode()).thenReturn("+44");
        when(country.nameCn()).thenReturn("英国");
        when(country.nameEn()).thenReturn("United Kingdom");
        when(country.iconUrl()).thenReturn(null);
        when(country.sortNo()).thenReturn(0);
        when(countryRepository.save(country))
                .thenThrow(new ObjectOptimisticLockingFailureException(Country.class, 11L));
        UpdateCountryCommand command = new UpdateCountryCommand(
                11L, "GB", "+44", "英国", "Great Britain", null, 1, 2,
                "并发更新", 7L, "127.0.0.1", "country-optimistic-race");

        BusinessException exception = assertThrows(BusinessException.class, () -> service.update(command));

        assertEquals(ProductErrorCode.COUNTRY_STATE_CONFLICT, exception.errorCode());
        ArgumentCaptor<OperationAuditCommand> auditCaptor = ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(operationAuditWriter).recordFailureSafely(auditCaptor.capture());
        assertEquals("COUNTRY_UPDATE", auditCaptor.getValue().operation());
        assertEquals(
                ProductErrorCode.COUNTRY_STATE_CONFLICT.code(),
                auditCaptor.getValue().details().get("errorCode"));
        verify(operationAuditWriter, never()).recordSuccess(any());
    }

    @Test
    void missingCountryMapsToNotFoundBeforePersistence() {
        when(countryRepository.findById(404L)).thenReturn(Optional.empty());
        UpdateCountryCommand command = new UpdateCountryCommand(
                404L, "ZZ", "+999", "测试地区", "Test Region", null, 0, 0,
                "目标不存在", 7L, "127.0.0.1", "country-missing");

        BusinessException exception = assertThrows(BusinessException.class, () -> service.update(command));

        assertEquals(ProductErrorCode.COUNTRY_NOT_FOUND, exception.errorCode());
        verify(countryRepository, never()).save(any());
        ArgumentCaptor<OperationAuditCommand> auditCaptor = ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(operationAuditWriter).recordFailureSafely(auditCaptor.capture());
        assertEquals("404", auditCaptor.getValue().targetId());
        assertEquals(
                ProductErrorCode.COUNTRY_NOT_FOUND.code(),
                auditCaptor.getValue().details().get("errorCode"));
    }
}
