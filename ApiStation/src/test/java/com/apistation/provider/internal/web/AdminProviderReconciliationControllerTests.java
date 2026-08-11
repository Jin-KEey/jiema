package com.apistation.provider.internal.web;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.internal.application.ProviderReconciliationQueryService;
import com.apistation.provider.internal.application.ProviderReconciliationReport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminProviderReconciliationControllerTests {

    @Test
    void requiresAdminAndAuditsControlledReadWithoutSensitiveReferences() throws Exception {
        PreAuthorize authorization = AdminProviderReconciliationController.class
                .getAnnotation(PreAuthorize.class);
        assertEquals("hasRole('ADMIN')", authorization.value());

        ProviderReconciliationQueryService service = mock(ProviderReconciliationQueryService.class);
        OperationAuditWriter auditWriter = mock(OperationAuditWriter.class);
        ProviderReconciliationReport report = new ProviderReconciliationReport(List.of(), List.of());
        when(service.report("en", 1, 25)).thenReturn(report);
        AdminProviderReconciliationController controller =
                new AdminProviderReconciliationController(service, auditWriter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");

        var response = controller.report(
                new AuthenticatedUser(7L, "admin", "Admin", Set.of("ADMIN"), 0L),
                "en", 1, 25, request);

        assertEquals(report, response.data());
        ArgumentCaptor<OperationAuditCommand> command =
                ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(auditWriter).recordSuccess(command.capture());
        assertEquals("PROVIDER", command.getValue().module());
        assertEquals("PROVIDER_RECONCILIATION_READ", command.getValue().operation());
        assertEquals("LUBAN", command.getValue().targetId());
        assertEquals(Set.of("providerCode", "language", "page", "localLimit"),
                command.getValue().details().keySet());
    }

    @Test
    void upstreamFailureIsAuditedAndMissingPrincipalFailsBeforeQuery() throws Exception {
        ProviderReconciliationQueryService service = mock(ProviderReconciliationQueryService.class);
        OperationAuditWriter auditWriter = mock(OperationAuditWriter.class);
        when(service.report("zh", 3, 10)).thenThrow(new SmsProviderException(
                "LUBAN", SmsProviderFailureType.TEMPORARILY_UNAVAILABLE, null));
        AdminProviderReconciliationController controller =
                new AdminProviderReconciliationController(service, auditWriter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        AuthenticatedUser admin = new AuthenticatedUser(
                7L, "admin", "Admin", Set.of("ADMIN"), 0L);

        assertThrows(SmsProviderException.class, () ->
                controller.report(admin, "zh", 3, 10, request));
        verify(auditWriter).recordFailureSafely(org.mockito.ArgumentMatchers.any());

        ProviderReconciliationQueryService untouchedService = mock(
                ProviderReconciliationQueryService.class);
        OperationAuditWriter untouchedAudit = mock(OperationAuditWriter.class);
        AdminProviderReconciliationController guarded =
                new AdminProviderReconciliationController(untouchedService, untouchedAudit);
        assertThrows(BusinessException.class, () ->
                guarded.report(null, "en", 1, 10, request));
        verifyNoInteractions(untouchedService, untouchedAudit);
    }
}
