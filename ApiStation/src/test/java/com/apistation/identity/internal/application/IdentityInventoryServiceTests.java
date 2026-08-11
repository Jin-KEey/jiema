package com.apistation.identity.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.identity.api.IdentityErrorCode;
import com.apistation.identity.internal.domain.IdentityInventory;
import com.apistation.identity.internal.domain.IdentityInventoryRepository;
import com.apistation.identity.internal.domain.IdentityProductConfigRepository;
import com.apistation.identity.internal.domain.IdentityPurchase;
import com.apistation.identity.internal.domain.IdentityPurchaseRepository;
import com.apistation.identity.internal.domain.IdentityPurchaseSearchResult;
import com.apistation.message.api.ProtectedSensitiveText;
import com.apistation.message.api.SensitiveTextProtector;
import com.apistation.message.api.SensitiveTextReader;
import com.apistation.wallet.api.WalletLedger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdentityInventoryServiceTests {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 8, 1, 10, 20);
    private static final String VALID_IDENTITY_NUMBER = "11010519491231002X";

    @Mock private IdentityExcelImportParser parser;
    @Mock private IdentityInventoryRepository inventoryRepository;
    @Mock private IdentityPurchaseRepository purchaseRepository;
    @Mock private IdentityProductConfigRepository configRepository;
    @Mock private SensitiveTextProtector protector;
    @Mock private SensitiveTextReader reader;
    @Mock private WalletLedger walletLedger;
    @Mock private OperationAuditWriter audit;

    private IdentityInventoryService service;

    @BeforeEach
    void setUp() {
        service = new IdentityInventoryService(
                parser,
                inventoryRepository,
                purchaseRepository,
                configRepository,
                protector,
                reader,
                walletLedger,
                audit,
                Clock.fixed(Instant.parse("2026-08-01T10:20:00Z"), ZoneOffset.UTC));
    }

    @Test
    void purchaseHistoryOnlyQueriesTheOpenTwentyMinuteWindowAndReturnsExpiry() {
        IdentityPurchase purchase = purchase(LocalDateTime.of(2026, 8, 1, 10, 1));
        when(purchaseRepository.searchVisibleByUserId(
                7L,
                LocalDateTime.of(2026, 8, 1, 10, 0),
                0,
                20)).thenReturn(new IdentityPurchaseSearchResult(List.of(purchase), 1, 1));
        when(inventoryRepository.findById(31L)).thenReturn(Optional.of(inventory(31L, false)));
        when(reader.decrypt("name-cipher", "k1")).thenReturn("张三");
        when(reader.decrypt("id-cipher", "k1")).thenReturn(VALID_IDENTITY_NUMBER);

        IdentityPurchasePage result = service.purchases(7L, 0, 20);

        assertEquals(1, result.totalElements());
        assertEquals(LocalDateTime.of(2026, 8, 1, 10, 21),
                result.items().getFirst().expiresAt());
    }

    @Test
    void replayAtExactTwentyMinuteBoundaryDoesNotRevealIdentityAgain() {
        IdentityPurchase expired = purchase(LocalDateTime.of(2026, 8, 1, 10, 0));
        when(purchaseRepository.findByUserIdAndIdempotencyKey(7L, "idem"))
                .thenReturn(Optional.of(expired));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.purchase(7L, "idem", "127.0.0.1", "trace"));

        assertEquals(IdentityErrorCode.PURCHASE_EXPIRED, exception.errorCode());
        verify(inventoryRepository, never()).findById(any());
        verify(walletLedger, never()).post(any());
    }

    @Test
    void manualCreateEncryptsAndAuditsOnlyLowSensitivityMetadata() {
        ProtectedSensitiveText protectedId = new ProtectedSensitiveText(
                "v1:id-cipher", "a".repeat(64), "k1");
        ProtectedSensitiveText protectedName = new ProtectedSensitiveText(
                "v1:name-cipher", "b".repeat(64), "k1");
        when(protector.protect(VALID_IDENTITY_NUMBER)).thenReturn(protectedId);
        when(protector.protect("张三")).thenReturn(protectedName);
        when(inventoryRepository.existsByIdentityNumberHash("a".repeat(64))).thenReturn(false);
        when(inventoryRepository.saveImported(any())).thenReturn(new IdentityInventory(
                31L,
                "v1:name-cipher",
                "k1",
                "v1:id-cipher",
                "a".repeat(64),
                "k1",
                false,
                null,
                null,
                NOW));
        when(reader.decrypt("v1:name-cipher", "k1")).thenReturn("张三");
        when(reader.decrypt("v1:id-cipher", "k1")).thenReturn(VALID_IDENTITY_NUMBER);

        IdentityInventoryItem result = service.addManual(
                " 张三 ", VALID_IDENTITY_NUMBER, 9L, "127.0.0.1", "trace");

        assertEquals(31L, result.id());
        ArgumentCaptor<OperationAuditCommand> auditCommand =
                ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(audit).recordSuccess(auditCommand.capture());
        assertEquals("31", auditCommand.getValue().targetId());
        assertEquals("MANUAL", auditCommand.getValue().details().get("source"));
        assertFalse(auditCommand.getValue().details().toString().contains("张三"));
        assertFalse(auditCommand.getValue().details().toString().contains(VALID_IDENTITY_NUMBER));
    }

    @Test
    void usedInventoryCannotBeDeletedAndUnusedInventoryRequiresAtomicDelete() {
        when(inventoryRepository.findByIdForUpdate(31L))
                .thenReturn(Optional.of(inventory(31L, true)));
        BusinessException used = assertThrows(
                BusinessException.class,
                () -> service.deleteUnused(31L, "重复录入", 9L, "127.0.0.1", "trace"));
        assertEquals(IdentityErrorCode.INVENTORY_DELETE_CONFLICT, used.errorCode());
        verify(inventoryRepository, never()).deleteUnused(31L);
        verify(audit).recordFailureSafely(org.mockito.ArgumentMatchers.any(OperationAuditCommand.class));

        when(inventoryRepository.findByIdForUpdate(32L))
                .thenReturn(Optional.of(inventory(32L, false)));
        when(inventoryRepository.deleteUnused(32L)).thenReturn(true);
        service.deleteUnused(32L, "重复录入", 9L, "127.0.0.1", "trace");

        verify(inventoryRepository).deleteUnused(32L);
        ArgumentCaptor<OperationAuditCommand> auditCommand =
                ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(audit).recordSuccess(auditCommand.capture());
        assertTrue(auditCommand.getValue().details().containsKey("reason"));
        assertEquals("32", auditCommand.getValue().targetId());
    }

    private static IdentityInventory inventory(Long id, boolean used) {
        return new IdentityInventory(
                id,
                "name-cipher",
                "k1",
                "id-cipher",
                "a".repeat(64),
                "k1",
                used,
                used ? 7L : null,
                used ? NOW.minusMinutes(1) : null,
                NOW.minusHours(1));
    }

    private static IdentityPurchase purchase(LocalDateTime purchasedAt) {
        return new IdentityPurchase(
                21L,
                31L,
                7L,
                new BigDecimal("5.0000"),
                "CNY",
                "idem",
                "freeze-no",
                "debit-no",
                purchasedAt);
    }
}
