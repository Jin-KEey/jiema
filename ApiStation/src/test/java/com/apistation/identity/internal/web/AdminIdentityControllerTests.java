package com.apistation.identity.internal.web;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.identity.internal.application.IdentityInventoryItem;
import com.apistation.identity.internal.application.IdentityInventoryService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.security.access.prepost.PreAuthorize;

import java.time.LocalDateTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminIdentityControllerTests {

    @Mock private IdentityInventoryService service;
    @Mock private HttpServletRequest request;

    @Test
    void manualCreateAndDeleteDelegateOnlyOperatorAndAuditMetadata() {
        AdminIdentityController controller = new AdminIdentityController(service);
        AuthenticatedUser admin = new AuthenticatedUser(
                9L, "admin", "管理员", Set.of("ADMIN", "USER"), 0);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        IdentityInventoryItem saved = new IdentityInventoryItem(
                31L,
                "张三",
                "11010519491231002X",
                false,
                null,
                null,
                LocalDateTime.of(2026, 8, 1, 10, 0));
        when(service.addManual(
                "张三", "11010519491231002X", 9L, "127.0.0.1", "trace"))
                .thenReturn(saved);
        MDC.put("requestId", "trace");
        try {
            var created = controller.createInventory(
                    admin,
                    new IdentityInventoryCreateRequest("张三", "11010519491231002X"),
                    request);
            assertEquals(201, created.getStatusCode().value());
            assertEquals("no-store", created.getHeaders().getCacheControl());

            var deleted = controller.deleteInventory(
                    admin, 31L, request);
            assertEquals(200, deleted.getStatusCode().value());
            assertEquals("no-store", deleted.getHeaders().getCacheControl());
            verify(service).deleteUnused(
                    31L, "管理员删除未使用身份库存（系统自动记录）", 9L, "127.0.0.1", "trace");
        } finally {
            MDC.clear();
        }
    }

    @Test
    void controllerRetainsAdminOnlyAuthorizationBoundary() {
        PreAuthorize authorization = AdminIdentityController.class
                .getAnnotation(PreAuthorize.class);
        assertNotNull(authorization);
        assertEquals("hasRole('ADMIN')", authorization.value());
    }
}
