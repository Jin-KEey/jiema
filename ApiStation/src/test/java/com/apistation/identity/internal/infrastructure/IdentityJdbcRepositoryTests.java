package com.apistation.identity.internal.infrastructure;

import com.apistation.identity.internal.domain.IdentityInventory;
import com.apistation.identity.internal.domain.IdentityPurchase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.jdbc.Sql;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@JdbcTest(properties = "spring.flyway.enabled=false")
@Import({JdbcIdentityInventoryRepository.class, JdbcIdentityPurchaseRepository.class})
@Sql("/sql/identity-repository-schema.sql")
class IdentityJdbcRepositoryTests {

    private final JdbcIdentityInventoryRepository inventoryRepository;
    private final JdbcIdentityPurchaseRepository purchaseRepository;

    @Autowired
    IdentityJdbcRepositoryTests(
            JdbcIdentityInventoryRepository inventoryRepository,
            JdbcIdentityPurchaseRepository purchaseRepository) {
        this.inventoryRepository = inventoryRepository;
        this.purchaseRepository = purchaseRepository;
    }

    @Test
    void lockedUnusedDeleteCannotRemoveAUsedInventoryFact() {
        IdentityInventory unused = inventoryRepository.saveImported(inventory("a", false));
        assertTrue(inventoryRepository.findByIdForUpdate(unused.id()).isPresent());
        assertTrue(inventoryRepository.deleteUnused(unused.id()));

        IdentityInventory used = inventoryRepository.saveImported(inventory("b", false));
        assertTrue(inventoryRepository.markUsed(
                used.id(), 7L, LocalDateTime.of(2026, 8, 1, 10, 1)));
        assertTrue(inventoryRepository.findByIdForUpdate(used.id()).orElseThrow().used());
        assertFalse(inventoryRepository.deleteUnused(used.id()));
        assertTrue(inventoryRepository.findById(used.id()).isPresent());
    }

    @Test
    void purchaseSearchExcludesTheExactVisibilityCutoff() {
        purchaseRepository.save(purchase("cutoff", LocalDateTime.of(2026, 8, 1, 10, 0)));
        purchaseRepository.save(purchase("visible", LocalDateTime.of(2026, 8, 1, 10, 0, 1)));

        var result = purchaseRepository.searchVisibleByUserId(
                7L, LocalDateTime.of(2026, 8, 1, 10, 0), 0, 20);

        assertEquals(1, result.totalElements());
        assertEquals("visible", result.items().getFirst().idempotencyKey());
    }

    private static IdentityInventory inventory(String hashSeed, boolean used) {
        return new IdentityInventory(
                null,
                "v1:name",
                "k1",
                "v1:id",
                hashSeed.repeat(64),
                "k1",
                used,
                null,
                null,
                LocalDateTime.of(2026, 8, 1, 10, 0));
    }

    private static IdentityPurchase purchase(String key, LocalDateTime purchasedAt) {
        return new IdentityPurchase(
                null,
                31L,
                7L,
                new BigDecimal("5.0000"),
                "CNY",
                key,
                "freeze-" + key,
                "debit-" + key,
                purchasedAt);
    }
}
