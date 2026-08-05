package com.apistation.wallet;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletPostingResult;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.application.OpenWalletAccountCommand;
import com.apistation.wallet.internal.application.OpenWalletAccountResult;
import com.apistation.wallet.internal.application.WalletAccountManagementService;
import com.apistation.wallet.internal.application.WalletTransactionPage;
import com.apistation.wallet.internal.application.WalletTransactionQuery;
import com.apistation.wallet.internal.application.WalletTransactionQueryService;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_WALLET_TRANSACTION_INTEGRATION_TEST",
        matches = "(?i)true")
class WalletTransactionMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final WalletAccountManagementService accountManagementService;
    private final WalletLedger walletLedger;
    private final WalletTransactionQueryService queryService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    WalletTransactionMySqlIntegrationTests(
            UserRegistrationService registrationService,
            WalletAccountManagementService accountManagementService,
            WalletLedger walletLedger,
            WalletTransactionQueryService queryService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.accountManagementService = accountManagementService;
        this.walletLedger = walletLedger;
        this.queryService = queryService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void realMySqlPersistsExactAtomicReferencedAndIdempotentLedgerThenRollsBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String username = "ledger_it_" + suffix.substring(0, 16);
        Long userId = registrationService.register(new RegisterUserCommand(
                username, "StrongPass123!", "MySQL 资金流水测试")).id();
        OpenWalletAccountResult opened = accountManagementService.open(new OpenWalletAccountCommand(
                userId, "CNY", "127.0.0.1", "mysql-ledger-open"));
        Long accountId = opened.account().id();

        WalletPostingResult recharge = post(userId, WalletTransactionType.RECHARGE,
                "50.1234", "mysql-recharge", "mysql-ledger-idem-1", null);
        WalletPostingResult freeze = post(userId, WalletTransactionType.FREEZE,
                "20.1000", "mysql-freeze", "mysql-ledger-idem-2", null);
        WalletPostingResult debit = post(userId, WalletTransactionType.DEBIT,
                "12.0000", "mysql-debit", "mysql-ledger-idem-3", freeze.transactionNo());
        WalletPostingResult unfreeze = post(userId, WalletTransactionType.UNFREEZE,
                "8.1000", "mysql-unfreeze", "mysql-ledger-idem-4", freeze.transactionNo());
        WalletPostingResult refund = post(userId, WalletTransactionType.REFUND,
                "2.0000", "mysql-refund", "mysql-ledger-idem-5", debit.transactionNo());
        WalletPostingResult replay = post(userId, WalletTransactionType.RECHARGE,
                "50.1234", "mysql-recharge", "mysql-ledger-idem-1", null);

        assertFalse(recharge.replayed());
        assertTrue(replay.replayed());
        assertEquals(recharge.transactionNo(), replay.transactionNo());
        assertEquals(new BigDecimal("40.1234"), refund.availableAfter());
        assertEquals(new BigDecimal("0.0000"), refund.frozenAfter());
        assertEquals(new BigDecimal("40.1234"), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class, accountId));
        assertEquals(new BigDecimal("0.0000"), jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?",
                BigDecimal.class, accountId));
        assertEquals(5L, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?", Long.class, accountId));
        assertEquals(5, jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where account_id = ?",
                Integer.class, accountId));
        assertEquals("FREEZE", jdbcTemplate.queryForObject(
                "select direction from wallet_transaction where transaction_no = ?",
                String.class, freeze.transactionNo()));
        assertEquals(freeze.transactionNo(), jdbcTemplate.queryForObject(
                "select reference_transaction_no from wallet_transaction where transaction_no = ?",
                String.class, debit.transactionNo()));
        assertEquals(5, jdbcTemplate.queryForObject("""
                select count(*) from wallet_transaction
                where account_id = ?
                  and amount = round(amount, 4)
                  and available_before >= 0 and available_after >= 0
                  and frozen_before >= 0 and frozen_after >= 0
                """, Integer.class, accountId));

        WalletTransactionPage page = queryService.searchMine(userId, new WalletTransactionQuery(
                null, accountId, "cny", null, null, null, 0, 10));
        assertEquals(5, page.totalElements());
        assertEquals(refund.transactionNo(), page.items().getFirst().transactionNo());

        BusinessException conflict = assertThrows(BusinessException.class, () -> walletLedger.post(
                new WalletPostingCommand(
                        userId,
                        "CNY",
                        WalletTransactionType.RECHARGE,
                        "mysql-recharge",
                        new BigDecimal("50.1235"),
                        "mysql-ledger-idem-1",
                        null,
                        "conflict")));
        assertEquals(WalletErrorCode.IDEMPOTENCY_CONFLICT, conflict.errorCode());
    }

    private WalletPostingResult post(
            Long userId,
            WalletTransactionType type,
            String amount,
            String bizNo,
            String idempotencyKey,
            String reference) {
        return walletLedger.post(new WalletPostingCommand(
                userId,
                "CNY",
                type,
                bizNo,
                new BigDecimal(amount),
                idempotencyKey,
                reference,
                "real mysql integration"));
    }
}
