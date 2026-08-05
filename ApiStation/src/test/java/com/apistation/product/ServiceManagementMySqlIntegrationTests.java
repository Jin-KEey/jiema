package com.apistation.product;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.internal.application.ChangeServiceStatusCommand;
import com.apistation.product.internal.application.CreateServiceCommand;
import com.apistation.product.internal.application.DeleteServiceCommand;
import com.apistation.product.internal.application.ServiceItem;
import com.apistation.product.internal.application.ServiceManagementService;
import com.apistation.product.internal.application.UpdateServiceCommand;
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
@EnabledIfEnvironmentVariable(named = "RUN_MYSQL_SERVICE_INTEGRATION_TEST", matches = "(?i)true")
class ServiceManagementMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final ServiceManagementService serviceManagementService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    ServiceManagementMySqlIntegrationTests(
            UserRegistrationService registrationService,
            ServiceManagementService serviceManagementService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.serviceManagementService = serviceManagementService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void serviceLifecycleAndAuditPersistAgainstRealMySqlAndRollBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String username = "service_it_" + suffix.substring(0, 16);
        String serviceCode = "SVC_" + suffix.substring(0, 12).toUpperCase();
        Long operatorId = registrationService.register(new RegisterUserCommand(
                username,
                "StrongPass123!",
                "MySQL 服务管理测试")).id();

        ServiceItem created = serviceManagementService.create(new CreateServiceCommand(
                serviceCode.toLowerCase(),
                "测试服务",
                "Test Platform",
                "真实 MySQL 生命周期测试",
                null,
                5,
                ServiceStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-service-create"));
        assertEquals(serviceCode, created.serviceCode());
        assertEquals(0, created.version());

        ServiceItem updated = serviceManagementService.update(new UpdateServiceCommand(
                created.id(),
                serviceCode.toLowerCase(),
                "测试服务更新",
                "Updated Platform",
                "更新后的描述",
                null,
                6,
                created.version(),
                "真实 MySQL 更新",
                operatorId,
                "127.0.0.1",
                "mysql-service-update"));
        assertEquals(serviceCode, updated.serviceCode());
        assertEquals(1, updated.version());

        ServiceItem inactive = serviceManagementService.changeStatus(new ChangeServiceStatusCommand(
                created.id(),
                ServiceStatus.INACTIVE,
                updated.version(),
                "真实 MySQL 下架",
                operatorId,
                "127.0.0.1",
                "mysql-service-status"));
        assertEquals(2, inactive.version());
        assertEquals("INACTIVE", jdbcTemplate.queryForObject(
                "select status from product_service where id = ?",
                String.class,
                created.id()));

        serviceManagementService.delete(new DeleteServiceCommand(
                created.id(),
                inactive.version(),
                "真实 MySQL 删除",
                operatorId,
                "127.0.0.1",
                "mysql-service-delete"));
        assertTrue(Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select deleted from product_service where id = ?",
                Boolean.class,
                created.id())));
        assertEquals(4, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and target_type = 'SERVICE' and result = 'SUCCESS'
                  and operation in ('SERVICE_CREATE', 'SERVICE_UPDATE', 'SERVICE_STATUS_CHANGE', 'SERVICE_DELETE')
                """, Integer.class, operatorId));
        assertEquals(4, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and target_type = 'SERVICE' and json_valid(detail_json) = 1
                """, Integer.class, operatorId));
    }
}
