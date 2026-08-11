package com.apistation.identity.internal.infrastructure;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.identity.internal.domain.IdentityInventory;
import com.apistation.identity.internal.domain.IdentityPurchase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_IDENTITY_INTEGRATION_TEST",
        matches = "(?i)true")
class IdentityJdbcMySqlIntegrationTests {

    private final JdbcIdentityInventoryRepository inventoryRepository;
    private final JdbcIdentityPurchaseRepository purchaseRepository;
    private final UserRegistrationService registrationService;

    @Autowired
    IdentityJdbcMySqlIntegrationTests(
            JdbcIdentityInventoryRepository inventoryRepository,
            JdbcIdentityPurchaseRepository purchaseRepository,
            UserRegistrationService registrationService) {
        this.inventoryRepository = inventoryRepository;
        this.purchaseRepository = purchaseRepository;
        this.registrationService = registrationService;
    }

    @Test
    @Transactional
    void realMySqlEnforcesLockedDeleteAndStrictVisibilityCutoff() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Long userId = registrationService.register(new RegisterUserCommand(
                "idgate_" + suffix.substring(0, 12),
                "StrongPass123!",
                "身份库存门禁用户")).id();
        IdentityInventory unused = inventoryRepository.saveImported(inventory(suffix, "a"));
        assertTrue(inventoryRepository.findByIdForUpdate(unused.id()).isPresent());
        assertTrue(inventoryRepository.deleteUnused(unused.id()));

        IdentityInventory used = inventoryRepository.saveImported(inventory(suffix, "b"));
        assertTrue(inventoryRepository.markUsed(
                used.id(), userId, LocalDateTime.of(2026, 8, 1, 10, 1)));
        assertTrue(inventoryRepository.findByIdForUpdate(used.id()).orElseThrow().used());
        assertFalse(inventoryRepository.deleteUnused(used.id()));

        LocalDateTime cutoff = LocalDateTime.of(2026, 8, 1, 10, 0);
        IdentityInventory cutoffInventory = inventoryRepository.saveImported(inventory(suffix, "c"));
        IdentityInventory visibleInventory = inventoryRepository.saveImported(inventory(suffix, "d"));
        purchaseRepository.save(purchase(
                cutoffInventory.id(), userId, suffix + "-cutoff", cutoff));
        purchaseRepository.save(purchase(
                visibleInventory.id(), userId, suffix + "-visible", cutoff.plusSeconds(1)));
        var result = purchaseRepository.searchVisibleByUserId(userId, cutoff, 0, 20);
        assertEquals(1, result.totalElements());
        assertEquals(suffix + "-visible", result.items().getFirst().idempotencyKey());
    }

    private static IdentityInventory inventory(String suffix, String marker) {
        String hash = (marker + suffix).repeat(2).substring(0, 64);
        return new IdentityInventory(
                null,
                "v1:name-" + marker,
                "k1",
                "v1:id-" + marker,
                hash,
                "k1",
                false,
                null,
                null,
                LocalDateTime.now());
    }

    private static IdentityPurchase purchase(
            Long inventoryId,
            Long userId,
            String key,
            LocalDateTime purchasedAt) {
        return new IdentityPurchase(
                null,
                inventoryId,
                userId,
                new BigDecimal("5.0000"),
                "CNY",
                key,
                "freeze-" + key,
                "debit-" + key,
                purchasedAt);
    }
}
