package com.apistation.provider.internal.web;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.provider.internal.application.ProviderAdminService;
import com.apistation.provider.internal.application.ProviderAdminSnapshot;
import com.apistation.provider.internal.application.ProviderStatusChangeCommand;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminProviderControllerTests {

    @Test
    void requiresAdminAndAuditsStatusChangeWithoutPersistingReasonText() {
        PreAuthorize authorization = AdminProviderController.class.getAnnotation(PreAuthorize.class);
        assertEquals("hasRole('ADMIN')", authorization.value());

        ProviderAdminService service = mock(ProviderAdminService.class);
        OperationAuditWriter auditWriter = mock(OperationAuditWriter.class);
        ProviderAdminSnapshot snapshot = new ProviderAdminSnapshot("LUBAN", false, List.of());
        when(service.changeStatus(any(ProviderStatusChangeCommand.class))).thenReturn(snapshot);
        AdminProviderController controller = new AdminProviderController(service, auditWriter);
        MockHttpServletRequest httpRequest = new MockHttpServletRequest();
        httpRequest.setRemoteAddr("127.0.0.1");

        var response = controller.changeStatus(
                new AuthenticatedUser(7L, "admin", "Admin", Set.of("ADMIN"), 0L),
                "luban",
                new ProviderStatusChangeRequest("ACTIVE", 4L, "恢复鲁班供应商"),
                httpRequest);

        assertEquals(snapshot, response.getBody().data());
        ArgumentCaptor<ProviderStatusChangeCommand> change =
                ArgumentCaptor.forClass(ProviderStatusChangeCommand.class);
        verify(service).changeStatus(change.capture());
        assertEquals("luban", change.getValue().providerCode());
        assertEquals("恢复鲁班供应商", change.getValue().reason());

        ArgumentCaptor<OperationAuditCommand> audit =
                ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(auditWriter).recordSuccess(audit.capture());
        assertEquals("PROVIDER_STATUS_CHANGE", audit.getValue().operation());
        assertEquals("LUBAN", audit.getValue().targetId());
        assertEquals(Set.of("targetStatus", "version", "reasonLength"),
                audit.getValue().details().keySet());
        assertFalseContainsReason(audit.getValue(), "恢复鲁班供应商");
    }

    @Test
    void failureIsAuditedAndMissingPrincipalStopsBeforeMutation() {
        ProviderAdminService service = mock(ProviderAdminService.class);
        OperationAuditWriter auditWriter = mock(OperationAuditWriter.class);
        when(service.changeStatus(any())).thenThrow(new IllegalStateException("synthetic failure"));
        AdminProviderController controller = new AdminProviderController(service, auditWriter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        AuthenticatedUser admin = new AuthenticatedUser(
                7L, "admin", "Admin", Set.of("ADMIN"), 0L);

        assertThrows(IllegalStateException.class, () -> controller.changeStatus(
                admin, "LUBAN",
                new ProviderStatusChangeRequest("MAINTENANCE", 0L, "上游紧急维护"),
                request));
        verify(auditWriter).recordFailureSafely(any());

        ProviderAdminService untouchedService = mock(ProviderAdminService.class);
        OperationAuditWriter untouchedAudit = mock(OperationAuditWriter.class);
        AdminProviderController guarded = new AdminProviderController(untouchedService, untouchedAudit);
        assertThrows(BusinessException.class, () -> guarded.changeStatus(
                null, "LUBAN",
                new ProviderStatusChangeRequest("ACTIVE", 0L, "恢复供应商路由"),
                request));
        verifyNoInteractions(untouchedService, untouchedAudit);
    }

    private static void assertFalseContainsReason(OperationAuditCommand command, String reason) {
        if (command.details().containsValue(reason)) {
            throw new AssertionError("operation audit must not retain the free-form reason");
        }
    }
}
