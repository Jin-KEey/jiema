package com.apistation.wallet;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.internal.application.ChangeWalletAccountStatusCommand;
import com.apistation.wallet.internal.application.OpenWalletAccountCommand;
import com.apistation.wallet.internal.application.OpenWalletAccountResult;
import com.apistation.wallet.internal.application.WalletAccountItem;
import com.apistation.wallet.internal.application.WalletAccountManagementService;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_MYSQL_WALLET_INTEGRATION_TEST", matches = "(?i)true")
class WalletAccountMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final WalletAccountManagementService managementService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    WalletAccountMySqlIntegrationTests(
            UserRegistrationService registrationService,
            WalletAccountManagementService managementService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void walletLifecycleExactBalancesIdempotencyAndAuditPersistAgainstRealMySqlAndRollBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String username = "wallet_it_" + suffix.substring(0, 16);
        Long userId = registrationService.register(new RegisterUserCommand(
                username, "StrongPass123!", "MySQL 钱包账户测试")).id();

        OpenWalletAccountResult opened = managementService.open(new OpenWalletAccountCommand(
                userId, "cny", "127.0.0.1", "mysql-wallet-open"));
        assertTrue(opened.created());
        WalletAccountItem account = opened.account();
        assertEquals("CNY", account.currency());
        assertEquals(new BigDecimal("0.0000"), account.availableBalance());
        assertEquals(new BigDecimal("0.0000"), account.frozenBalance());
        assertEquals(0, account.version());

        OpenWalletAccountResult repeated = managementService.open(new OpenWalletAccountCommand(
                userId, "CNY", "127.0.0.1", "mysql-wallet-open-repeat"));
        assertFalse(repeated.created());
        assertEquals(account.id(), repeated.account().id());
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from wallet_account where user_id = ? and currency = 'CNY'
                """, Integer.class, userId));

        WalletAccountItem frozen = managementService.changeStatus(new ChangeWalletAccountStatusCommand(
                account.id(), WalletStatus.FROZEN, account.version(), "真实 MySQL 冻结",
                userId, "127.0.0.1", "mysql-wallet-freeze"));
        assertEquals(1, frozen.version());
        assertEquals(WalletStatus.FROZEN, frozen.status());

        WalletAccountItem active = managementService.changeStatus(new ChangeWalletAccountStatusCommand(
                account.id(), WalletStatus.ACTIVE, frozen.version(), "真实 MySQL 恢复",
                userId, "127.0.0.1", "mysql-wallet-active"));
        assertEquals(2, active.version());
        assertEquals(WalletStatus.ACTIVE, active.status());
        assertEquals(new BigDecimal("0.0000"), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class, account.id()));
        assertEquals(new BigDecimal("0.0000"), jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?",
                BigDecimal.class, account.id()));

        assertEquals(3, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and target_type = 'WALLET_ACCOUNT' and result = 'SUCCESS'
                  and operation in ('WALLET_ACCOUNT_CREATE', 'WALLET_ACCOUNT_STATUS_CHANGE')
                """, Integer.class, userId));
        assertEquals(3, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and target_type = 'WALLET_ACCOUNT' and json_valid(detail_json) = 1
                """, Integer.class, userId));
    }
}
