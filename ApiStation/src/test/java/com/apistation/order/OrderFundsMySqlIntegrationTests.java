package com.apistation.order;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.order.api.OrderFundResult;
import com.apistation.order.api.OrderFunds;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
import com.apistation.product.api.CountryStatus;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.api.SkuStatus;
import com.apistation.product.internal.application.CountryItem;
import com.apistation.product.internal.application.CountryManagementService;
import com.apistation.product.internal.application.CreateCountryCommand;
import com.apistation.product.internal.application.CreateServiceCommand;
import com.apistation.product.internal.application.CreateSkuCommand;
import com.apistation.product.internal.application.ServiceItem;
import com.apistation.product.internal.application.ServiceManagementService;
import com.apistation.product.internal.application.SkuItem;
import com.apistation.product.internal.application.SkuManagementService;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.application.OpenWalletAccountCommand;
import com.apistation.wallet.internal.application.OpenWalletAccountResult;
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
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_ORDER_FUNDS_INTEGRATION_TEST",
        matches = "(?i)true")
class OrderFundsMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final CountryManagementService countryManagementService;
    private final ServiceManagementService serviceManagementService;
    private final SkuManagementService skuManagementService;
    private final WalletAccountManagementService walletAccountManagementService;
    private final WalletLedger walletLedger;
    private final OrderCreationService orderCreationService;
    private final OrderFunds orderFunds;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    OrderFundsMySqlIntegrationTests(
            UserRegistrationService registrationService,
            CountryManagementService countryManagementService,
            ServiceManagementService serviceManagementService,
            SkuManagementService skuManagementService,
            WalletAccountManagementService walletAccountManagementService,
            WalletLedger walletLedger,
            OrderCreationService orderCreationService,
            OrderFunds orderFunds,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.countryManagementService = countryManagementService;
        this.serviceManagementService = serviceManagementService;
        this.skuManagementService = skuManagementService;
        this.walletAccountManagementService = walletAccountManagementService;
        this.walletLedger = walletLedger;
        this.orderCreationService = orderCreationService;
        this.orderFunds = orderFunds;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void realMySqlFreezesDebitsUnfreezesAndRefundsExactlyThenRollsBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase();
        Long userId = registrationService.register(new RegisterUserCommand(
                "order_fund_it_" + suffix.substring(0, 14),
                "StrongPass123!",
                "MySQL 订单资金测试")).id();
        CountryItem country = countryManagementService.create(new CreateCountryCommand(
                "F" + suffix.substring(0, 7),
                "+998",
                "资金测试地区",
                "Fund Test Region",
                null,
                0,
                CountryStatus.ACTIVE,
                userId,
                "127.0.0.1",
                "mysql-funds-country"));
        ServiceItem service = serviceManagementService.create(new CreateServiceCommand(
                "FUND_" + suffix.substring(0, 12),
                "资金测试服务",
                "Fund Test",
                "真实 MySQL 订单资金测试",
                null,
                0,
                ServiceStatus.ACTIVE,
                userId,
                "127.0.0.1",
                "mysql-funds-service"));
        SkuItem sku = skuManagementService.create(new CreateSkuCommand(
                "FUND_SKU_" + suffix.substring(0, 20),
                country.id(),
                service.id(),
                "ANY",
                new BigDecimal("6.7890"),
                "CNY",
                1200,
                3,
                0,
                SkuStatus.ACTIVE,
                userId,
                "127.0.0.1",
                "mysql-funds-sku"));
        OpenWalletAccountResult opened = walletAccountManagementService.open(
                new OpenWalletAccountCommand(
                        userId, "CNY", "127.0.0.1", "mysql-funds-wallet"));
        walletLedger.post(new WalletPostingCommand(
                userId,
                "CNY",
                WalletTransactionType.RECHARGE,
                "FUNDS-TEST-" + suffix.substring(0, 16),
                new BigDecimal("20.0000"),
                "mysql-funds-recharge-" + suffix,
                null,
                "订单资金测试入账"));

        CreateOrderResult firstOrder = orderCreationService.create(new CreateOrderCommand(
                userId, sku.id(), "mysql-funds-order-one-" + suffix,
                "127.0.0.1", "mysql-funds-order-one"));
        assertBalances(opened.account().id(), "13.2110", "6.7890");
        OrderFundResult debit = orderFunds.debit(firstOrder.order().orderNo());
        OrderFundResult debitReplay = orderFunds.debit(firstOrder.order().orderNo());
        assertFalse(debit.replayed());
        assertTrue(debitReplay.replayed());
        assertEquals(debit.transactionNo(), debitReplay.transactionNo());
        assertBalances(opened.account().id(), "13.2110", "0.0000");
        OrderFundResult refund = orderFunds.refund(firstOrder.order().orderNo());
        OrderFundResult refundReplay = orderFunds.refund(firstOrder.order().orderNo());
        assertFalse(refund.replayed());
        assertTrue(refundReplay.replayed());
        assertEquals(refund.transactionNo(), refundReplay.transactionNo());
        assertEquals(debit.transactionNo(), refund.referenceTransactionNo());
        assertBalances(opened.account().id(), "20.0000", "0.0000");

        CreateOrderResult secondOrder = orderCreationService.create(new CreateOrderCommand(
                userId, sku.id(), "mysql-funds-order-two-" + suffix,
                "127.0.0.1", "mysql-funds-order-two"));
        assertBalances(opened.account().id(), "13.2110", "6.7890");
        OrderFundResult unfreeze = orderFunds.unfreeze(secondOrder.order().orderNo());
        OrderFundResult unfreezeReplay = orderFunds.unfreeze(secondOrder.order().orderNo());
        assertFalse(unfreeze.replayed());
        assertTrue(unfreezeReplay.replayed());
        assertEquals(unfreeze.transactionNo(), unfreezeReplay.transactionNo());
        assertBalances(opened.account().id(), "20.0000", "0.0000");

        assertEquals(6, jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where user_id = ?",
                Integer.class,
                userId));
        assertEquals(2, jdbcTemplate.queryForObject(
                "select count(*) from sms_order where user_id = ? and status = 'CREATED'",
                Integer.class,
                userId));
        assertEquals(2, jdbcTemplate.queryForObject(
                "select count(*) from sms_order_status_log where operator_id = ? and reason_code = 'ORDER_CREATED'",
                Integer.class,
                userId));
    }

    private void assertBalances(Long accountId, String available, String frozen) {
        assertEquals(new BigDecimal(available), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId));
        assertEquals(new BigDecimal(frozen), jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId));
    }
}
