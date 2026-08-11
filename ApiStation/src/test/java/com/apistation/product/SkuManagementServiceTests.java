package com.apistation.product;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.CountryStatus;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.api.SkuStatus;
import com.apistation.product.internal.application.CreateSkuCommand;
import com.apistation.product.internal.application.ProductOperationAudit;
import com.apistation.product.internal.application.SkuManagementService;
import com.apistation.product.internal.application.UpdateSkuCommand;
import com.apistation.product.internal.domain.Country;
import com.apistation.product.internal.domain.CountryRepository;
import com.apistation.product.internal.domain.ProductSku;
import com.apistation.product.internal.domain.ProductSkuRepository;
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

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SkuManagementServiceTests {

    @Mock private ProductSkuRepository productSkuRepository;
    @Mock private CountryRepository countryRepository;
    @Mock private ServiceProjectRepository serviceProjectRepository;
    @Mock private OperationAuditWriter operationAuditWriter;
    @Mock private Country country;
    @Mock private ServiceProject serviceProject;
    @Mock private ProductSku sku;

    private SkuManagementService service;

    @BeforeEach
    void setUp() {
        service = new SkuManagementService(
                productSkuRepository,
                countryRepository,
                serviceProjectRepository,
                new ProductOperationAudit(operationAuditWriter));
    }

    @Test
    void databaseSkuCodeRaceMapsToStableConflictAndFailureAudit() {
        prepareAvailableAssociations();
        when(productSkuRepository.save(any(ProductSku.class)))
                .thenThrow(new DataIntegrityViolationException("uk_product_sku_code"));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.create(createCommand("telegram_cn", "ANY", "CNY")));

        assertEquals(ProductErrorCode.SKU_CODE_ALREADY_EXISTS, exception.errorCode());
        assertFailureAudit("SKU_CREATE", ProductErrorCode.SKU_CODE_ALREADY_EXISTS);
        verify(operationAuditWriter, never()).recordSuccess(any());
    }

    @Test
    void databaseDimensionRaceMapsToStableConflictAndFailureAudit() {
        prepareAvailableAssociations();
        when(productSkuRepository.save(any(ProductSku.class)))
                .thenThrow(new DataIntegrityViolationException("uk_product_sku_dimension"));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.create(createCommand("telegram_cn_2", "ANY", "CNY")));

        assertEquals(ProductErrorCode.SKU_DIMENSION_ALREADY_EXISTS, exception.errorCode());
        assertFailureAudit("SKU_CREATE", ProductErrorCode.SKU_DIMENSION_ALREADY_EXISTS);
        verify(operationAuditWriter, never()).recordSuccess(any());
    }

    @Test
    void databaseOptimisticConflictMapsToStableConflictAndFailureAudit() {
        when(productSkuRepository.findById(11L)).thenReturn(Optional.of(sku));
        when(sku.id()).thenReturn(11L);
        when(sku.version()).thenReturn(2L);
        when(sku.skuCode()).thenReturn("TELEGRAM_CN");
        when(sku.country()).thenReturn(country);
        when(sku.serviceProject()).thenReturn(serviceProject);
        when(sku.operatorCode()).thenReturn("ANY");
        when(sku.salePrice()).thenReturn(new BigDecimal("1.2500"));
        when(sku.currency()).thenReturn("CNY");
        when(sku.validitySeconds()).thenReturn(1200);
        when(sku.dailyLimitPerUser()).thenReturn(null);
        when(sku.sortNo()).thenReturn(0);
        when(country.id()).thenReturn(1L);
        when(country.status()).thenReturn(CountryStatus.ACTIVE);
        when(serviceProject.id()).thenReturn(2L);
        when(serviceProject.status()).thenReturn(ServiceStatus.ACTIVE);
        when(countryRepository.findById(1L)).thenReturn(Optional.of(country));
        when(serviceProjectRepository.findById(2L)).thenReturn(Optional.of(serviceProject));
        when(productSkuRepository.save(sku))
                .thenThrow(new ObjectOptimisticLockingFailureException(ProductSku.class, 11L));
        UpdateSkuCommand command = new UpdateSkuCommand(
                11L, "telegram_cn", 1L, 2L, "any", new BigDecimal("1.3500"), "cny",
                1200, null, 0, 2, "并发更新", 7L, "127.0.0.1", "sku-optimistic-race");

        BusinessException exception = assertThrows(BusinessException.class, () -> service.update(command));

        assertEquals(ProductErrorCode.SKU_STATE_CONFLICT, exception.errorCode());
        assertFailureAudit("SKU_UPDATE", ProductErrorCode.SKU_STATE_CONFLICT);
        verify(operationAuditWriter, never()).recordSuccess(any());
    }

    @Test
    void missingSkuMapsToNotFoundBeforePersistence() {
        when(productSkuRepository.findById(404L)).thenReturn(Optional.empty());
        UpdateSkuCommand command = new UpdateSkuCommand(
                404L, "unknown_sku", 1L, 2L, "ANY", new BigDecimal("1.0000"), "CNY",
                1200, null, 0, 0, "目标不存在", 7L, "127.0.0.1", "sku-missing");

        BusinessException exception = assertThrows(BusinessException.class, () -> service.update(command));

        assertEquals(ProductErrorCode.SKU_NOT_FOUND, exception.errorCode());
        verify(productSkuRepository, never()).save(any());
        assertFailureAudit("SKU_UPDATE", ProductErrorCode.SKU_NOT_FOUND);
    }

    private void prepareAvailableAssociations() {
        when(countryRepository.findById(1L)).thenReturn(Optional.of(country));
        when(country.status()).thenReturn(CountryStatus.ACTIVE);
        when(serviceProjectRepository.findById(2L)).thenReturn(Optional.of(serviceProject));
        when(serviceProject.status()).thenReturn(ServiceStatus.ACTIVE);
    }

    private CreateSkuCommand createCommand(String skuCode, String operatorCode, String currency) {
        return new CreateSkuCommand(
                skuCode, 1L, 2L, operatorCode, new BigDecimal("1.2500"), currency,
                1200, null, 0, SkuStatus.ACTIVE, 7L, "127.0.0.1", "sku-race");
    }

    private void assertFailureAudit(String operation, ProductErrorCode errorCode) {
        ArgumentCaptor<OperationAuditCommand> captor = ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(operationAuditWriter).recordFailureSafely(captor.capture());
        assertEquals(operation, captor.getValue().operation());
        assertEquals(errorCode.code(), captor.getValue().details().get("errorCode"));
    }
}
