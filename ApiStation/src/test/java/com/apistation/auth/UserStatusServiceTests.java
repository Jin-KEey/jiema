package com.apistation.auth;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.internal.application.ChangeUserStatusCommand;
import com.apistation.auth.internal.application.ManagedUserStatus;
import com.apistation.auth.internal.application.OperationAuditService;
import com.apistation.auth.internal.application.UserStatusService;
import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import com.apistation.common.api.error.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserStatusServiceTests {

    @Mock
    private UserRepository userRepository;

    @Mock
    private OperationAuditService operationAuditService;

    private UserStatusService userStatusService;

    @BeforeEach
    void setUp() {
        userStatusService = new UserStatusService(userRepository, operationAuditService);
    }

    @Test
    void missingTargetReturnsStableErrorAndRecordsFailureAudit() {
        ChangeUserStatusCommand command = command();
        when(userRepository.findById(command.targetUserId())).thenReturn(Optional.empty());

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> userStatusService.changeStatus(command));

        assertEquals(AuthErrorCode.USER_NOT_FOUND, exception.errorCode());
        verify(operationAuditService).recordUserStatusChangeFailure(
                command,
                null,
                AuthErrorCode.USER_NOT_FOUND);
        verify(operationAuditService, never()).recordUserStatusChangeSuccess(
                command,
                "ACTIVE",
                "DISABLED");
    }

    @Test
    void optimisticLockConflictReturnsStableErrorAndRecordsFailureAudit() {
        ChangeUserStatusCommand command = command();
        User targetUser = User.register("conflict_target", "{bcrypt}hash", "冲突用户");
        when(userRepository.findById(command.targetUserId())).thenReturn(Optional.of(targetUser));
        when(userRepository.save(targetUser)).thenThrow(
                new ObjectOptimisticLockingFailureException(User.class, command.targetUserId()));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> userStatusService.changeStatus(command));

        assertEquals(AuthErrorCode.USER_STATE_CONFLICT, exception.errorCode());
        verify(operationAuditService).recordUserStatusChangeFailure(
                command,
                "ACTIVE",
                AuthErrorCode.USER_STATE_CONFLICT);
        verify(operationAuditService, never()).recordUserStatusChangeSuccess(
                command,
                "ACTIVE",
                "DISABLED");
    }

    private ChangeUserStatusCommand command() {
        return new ChangeUserStatusCommand(
                1L,
                2L,
                ManagedUserStatus.DISABLED,
                "权限模块冲突测试",
                "127.0.0.1",
                "status-service-test");
    }
}
