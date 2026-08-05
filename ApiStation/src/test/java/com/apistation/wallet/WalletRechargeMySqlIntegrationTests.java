package com.apistation.wallet;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletRechargeStatus;
import com.apistation.wallet.internal.application.CreateWalletRechargeCommand;
import com.apistation.wallet.internal.application.CreateWalletRechargeResult;
import com.apistation.wallet.internal.application.OpenWalletAccountCommand;
import com.apistation.wallet.internal.application.OpenWalletAccountResult;
import com.apistation.wallet.internal.application.WalletAccountManagementService;
import com.apistation.wallet.internal.application.WalletRechargePage;
import com.apistation.wallet.internal.application.WalletRechargeQuery;
import com.apistation.wallet.internal.application.WalletRechargeQueryService;
import com.apistation.wallet.internal.application.WalletRechargeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_WALLET_RECHARGE_INTEGRATION_TEST",
        matches = "(?i)true")
class WalletRechargeMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final WalletAccountManagementService accountManagementService;
    private final WalletRechargeService rechargeService;
    private final WalletRechargeQueryService queryService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    WalletRechargeMySqlIntegrationTests(
            UserRegistrationService registrationService,
            WalletAccountManagementService accountManagementService,
            WalletRechargeService rechargeService,
            WalletRechargeQueryService queryService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.accountManagementService = accountManagementService;
        this.rechargeService = rechargeService;
        this.queryService = queryService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void realMySqlPersistsExactAtomicVersionedAndIdempotentRechargeThenRollsBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String username = "recharge_it_" + suffix.substring(0, 16);
        Long userId = registrationService.register(new RegisterUserCommand(
                username, "StrongPass123!", "MySQL 模拟充值测试")).id();
        OpenWalletAccountResult opened = accountManagementService.open(new OpenWalletAccountCommand(
                userId, "CNY", "127.0.0.1", "mysql-recharge-open"));
        Long accountId = opened.account().id();

        CreateWalletRechargeCommand command = new CreateWalletRechargeCommand(
                userId,
                "cny",
                new BigDecimal("18.1234"),
                "mysql-recharge-idem-" + suffix);
        CreateWalletRechargeResult created = rechargeService.createTest(command);
        CreateWalletRechargeResult replayed = rechargeService.createTest(command);

        assertTrue(created.created());
        assertFalse(replayed.created());
        assertEquals(created.recharge().rechargeNo(), replayed.recharge().rechargeNo());
        assertEquals(WalletRechargeStatus.PAID, created.recharge().status());
        assertEquals(new BigDecimal("18.1234"), created.recharge().amount());
        assertNotNull(created.recharge().paidAt());
        assertEquals(1L, created.recharge().version());
        assertEquals(new BigDecimal("18.1234"), jdbcTemplate.queryForObject(
                "select amount from wallet_recharge_order where recharge_no = ?",
                BigDecimal.class,
                created.recharge().rechargeNo()));
        assertEquals("PAID", jdbcTemplate.queryForObject(
                "select status from wallet_recharge_order where recharge_no = ?",
                String.class,
                created.recharge().rechargeNo()));
        assertEquals(1L, jdbcTemplate.queryForObject(
                "select version from wallet_recharge_order where recharge_no = ?",
                Long.class,
                created.recharge().rechargeNo()));
        assertEquals(new BigDecimal("18.1234"), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId));
        assertEquals(1L, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?", Long.class, accountId));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where user_id = ?",
                Integer.class,
                userId));
        assertEquals(created.recharge().rechargeNo(), jdbcTemplate.queryForObject(
                "select biz_no from wallet_transaction where user_id = ?",
                String.class,
                userId));

        WalletRechargePage page = queryService.searchMine(userId, new WalletRechargeQuery(
                null, accountId, "cny", null, WalletRechargeStatus.PAID, 0, 10));
        assertEquals(1, page.totalElements());
        assertEquals(created.recharge().rechargeNo(), page.items().getFirst().rechargeNo());

        BusinessException conflict = assertThrows(
                BusinessException.class,
                () -> rechargeService.createTest(new CreateWalletRechargeCommand(
                        userId,
                        "CNY",
                        new BigDecimal("18.1235"),
                        command.idempotencyKey())));
        assertEquals(WalletErrorCode.RECHARGE_IDEMPOTENCY_CONFLICT, conflict.errorCode());
    }
}
