package com.apistation.product;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.product.api.CountryStatus;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.api.SkuStatus;
import com.apistation.product.internal.application.ChangeSkuStatusCommand;
import com.apistation.product.internal.application.CountryItem;
import com.apistation.product.internal.application.CountryManagementService;
import com.apistation.product.internal.application.CreateCountryCommand;
import com.apistation.product.internal.application.CreateServiceCommand;
import com.apistation.product.internal.application.CreateSkuCommand;
import com.apistation.product.internal.application.DeleteSkuCommand;
import com.apistation.product.internal.application.ServiceItem;
import com.apistation.product.internal.application.ServiceManagementService;
import com.apistation.product.internal.application.SkuItem;
import com.apistation.product.internal.application.SkuManagementService;
import com.apistation.product.internal.application.UpdateSkuCommand;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_MYSQL_SKU_INTEGRATION_TEST", matches = "(?i)true")
class SkuManagementMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final CountryManagementService countryManagementService;
    private final ServiceManagementService serviceManagementService;
    private final SkuManagementService skuManagementService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    SkuManagementMySqlIntegrationTests(
            UserRegistrationService registrationService,
            CountryManagementService countryManagementService,
            ServiceManagementService serviceManagementService,
            SkuManagementService skuManagementService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.countryManagementService = countryManagementService;
        this.serviceManagementService = serviceManagementService;
        this.skuManagementService = skuManagementService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void skuLifecyclePriceAndAuditPersistAgainstRealMySqlAndRollBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String username = "sku_it_" + suffix.substring(0, 16);
        String countryCode = "X" + suffix.substring(0, 7).toUpperCase();
        String serviceCode = "SVC_" + suffix.substring(0, 12).toUpperCase();
        String skuCode = "SKU_" + suffix.substring(0, 20).toUpperCase();
        Long operatorId = registrationService.register(new RegisterUserCommand(
                username, "StrongPass123!", "MySQL SKU 管理测试")).id();

        CountryItem country = countryManagementService.create(new CreateCountryCommand(
                countryCode, "+999", "测试地区", "Test Region", null, 0, CountryStatus.ACTIVE,
                operatorId, "127.0.0.1", "mysql-sku-country"));
        ServiceItem service = serviceManagementService.create(new CreateServiceCommand(
                serviceCode, "测试服务", "Test Platform", "SKU 测试服务", null, 0, ServiceStatus.ACTIVE,
                operatorId, "127.0.0.1", "mysql-sku-service"));

        SkuItem created = skuManagementService.create(new CreateSkuCommand(
                skuCode.toLowerCase(),
                country.id(),
                service.id(),
                "any",
                new BigDecimal("1.2345"),
                "cny",
                1200,
                5,
                3,
                SkuStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-sku-create"));
        assertEquals(skuCode, created.skuCode());
        assertEquals(new BigDecimal("1.2345"), created.salePrice());
        assertEquals(0, created.version());

        SkuItem updated = skuManagementService.update(new UpdateSkuCommand(
                created.id(),
                skuCode.toLowerCase(),
                country.id(),
                service.id(),
                "any",
                new BigDecimal("2.3456"),
                "cny",
                1800,
                8,
                4,
                created.version(),
                "真实 MySQL 调价",
                operatorId,
                "127.0.0.1",
                "mysql-sku-update"));
        assertEquals(new BigDecimal("2.3456"), updated.salePrice());
        assertEquals(1, updated.version());
        assertEquals(new BigDecimal("2.3456"), jdbcTemplate.queryForObject(
                "select sale_price from product_sku where id = ?", BigDecimal.class, created.id()));

        SkuItem inactive = skuManagementService.changeStatus(new ChangeSkuStatusCommand(
                created.id(), SkuStatus.INACTIVE, updated.version(), "真实 MySQL 下架",
                operatorId, "127.0.0.1", "mysql-sku-status"));
        assertEquals(2, inactive.version());

        skuManagementService.delete(new DeleteSkuCommand(
                created.id(), inactive.version(), "真实 MySQL 删除",
                operatorId, "127.0.0.1", "mysql-sku-delete"));
        assertTrue(Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select deleted from product_sku where id = ?", Boolean.class, created.id())));
        assertEquals(4, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and target_type = 'SKU' and result = 'SUCCESS'
                  and operation in ('SKU_CREATE', 'SKU_UPDATE', 'SKU_STATUS_CHANGE', 'SKU_DELETE')
                """, Integer.class, operatorId));
        assertEquals(4, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and target_type = 'SKU' and json_valid(detail_json) = 1
                """, Integer.class, operatorId));
    }
}
