package com.apistation.product;

import com.apistation.product.internal.application.ChangeCountryStatusCommand;
import com.apistation.product.internal.application.CountryItem;
import com.apistation.product.internal.application.CountryManagementService;
import com.apistation.product.internal.application.CreateCountryCommand;
import com.apistation.product.internal.application.DeleteCountryCommand;
import com.apistation.product.internal.application.UpdateCountryCommand;
import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.product.api.CountryStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_MYSQL_COUNTRY_INTEGRATION_TEST", matches = "(?i)true")
class CountryManagementMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final CountryManagementService countryManagementService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    CountryManagementMySqlIntegrationTests(
            UserRegistrationService registrationService,
            CountryManagementService countryManagementService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.countryManagementService = countryManagementService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void countryLifecycleAndAuditPersistAgainstRealMySqlAndRollBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String username = "country_it_" + suffix.substring(0, 16);
        String countryCode = "T" + suffix.substring(0, 7).toUpperCase();
        Long operatorId = registrationService.register(new RegisterUserCommand(
                username,
                "StrongPass123!",
                "MySQL 国家管理测试")).id();

        CountryItem created = countryManagementService.create(new CreateCountryCommand(
                countryCode,
                "+999",
                "测试地区",
                "Test Region",
                null,
                5,
                CountryStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-country-create"));
        assertEquals(0, created.version());

        CountryItem updated = countryManagementService.update(new UpdateCountryCommand(
                created.id(),
                countryCode.toLowerCase(),
                "+999",
                "测试地区更新",
                "Updated Test Region",
                null,
                6,
                created.version(),
                "真实 MySQL 更新",
                operatorId,
                "127.0.0.1",
                "mysql-country-update"));
        assertEquals(countryCode, updated.countryCode());
        assertEquals(1, updated.version());

        CountryItem inactive = countryManagementService.changeStatus(new ChangeCountryStatusCommand(
                created.id(),
                CountryStatus.INACTIVE,
                updated.version(),
                "真实 MySQL 下架",
                operatorId,
                "127.0.0.1",
                "mysql-country-status"));
        assertEquals(2, inactive.version());
        assertEquals("INACTIVE", jdbcTemplate.queryForObject(
                "select status from product_country where id = ?",
                String.class,
                created.id()));

        countryManagementService.delete(new DeleteCountryCommand(
                created.id(),
                inactive.version(),
                "真实 MySQL 删除",
                operatorId,
                "127.0.0.1",
                "mysql-country-delete"));
        assertTrue(Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select deleted from product_country where id = ?",
                Boolean.class,
                created.id())));
        assertEquals(4, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and target_type = 'COUNTRY' and result = 'SUCCESS'
                  and operation in ('COUNTRY_CREATE', 'COUNTRY_UPDATE', 'COUNTRY_STATUS_CHANGE', 'COUNTRY_DELETE')
                """, Integer.class, operatorId));
        assertEquals(4, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and target_type = 'COUNTRY' and json_valid(detail_json) = 1
                """, Integer.class, operatorId));

    }
}
