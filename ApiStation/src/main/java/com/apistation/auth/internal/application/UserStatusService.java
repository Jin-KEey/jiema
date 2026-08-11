package com.apistation.auth.internal.application;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import com.apistation.common.api.error.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserStatusService {

    private static final Logger log = LoggerFactory.getLogger(UserStatusService.class);

    private final UserRepository userRepository;
    private final OperationAuditService operationAuditService;

    public UserStatusService(
            UserRepository userRepository,
            OperationAuditService operationAuditService) {
        this.userRepository = userRepository;
        this.operationAuditService = operationAuditService;
    }

    @Transactional
    public ChangeUserStatusResult changeStatus(ChangeUserStatusCommand command) {
        if (command.operatorId().equals(command.targetUserId())) {
            operationAuditService.recordUserStatusChangeFailure(
                    command,
                    null,
                    AuthErrorCode.CANNOT_CHANGE_OWN_STATUS);
            throw new BusinessException(AuthErrorCode.CANNOT_CHANGE_OWN_STATUS);
        }
        User user = userRepository.findById(command.targetUserId()).orElse(null);
        if (user == null) {
            operationAuditService.recordUserStatusChangeFailure(
                    command,
                    null,
                    AuthErrorCode.USER_NOT_FOUND);
            throw new BusinessException(AuthErrorCode.USER_NOT_FOUND);
        }
        if (user.userType() != User.UserType.NORMAL
                || userRepository.findActiveRoleCodes(user.id()).contains("ADMIN")) {
            operationAuditService.recordUserStatusChangeFailure(
                    command,
                    user.status().name(),
                    AuthErrorCode.USER_NOT_MANAGEABLE);
            throw new BusinessException(AuthErrorCode.USER_NOT_MANAGEABLE);
        }
        User.UserStatus targetStatus = User.UserStatus.valueOf(command.targetStatus().name());
        User.UserStatus previousStatus = user.status();
        if (previousStatus == targetStatus) {
            operationAuditService.recordUserStatusChangeFailure(
                    command,
                    previousStatus.name(),
                    AuthErrorCode.INVALID_STATUS_TRANSITION);
            throw new BusinessException(AuthErrorCode.INVALID_STATUS_TRANSITION);
        }

        user.changeManagedStatus(targetStatus);
        try {
            userRepository.save(user);
        } catch (ObjectOptimisticLockingFailureException exception) {
            operationAuditService.recordUserStatusChangeFailure(
                    command,
                    previousStatus.name(),
                    AuthErrorCode.USER_STATE_CONFLICT);
            throw new BusinessException(AuthErrorCode.USER_STATE_CONFLICT);
        }
        operationAuditService.recordUserStatusChangeSuccess(
                command,
                previousStatus.name(),
                targetStatus.name());
        log.info(
                "user_status_changed operator_id={} target_user_id={} from_status={} to_status={} reason_length={}",
                command.operatorId(),
                command.targetUserId(),
                previousStatus,
                targetStatus,
                command.reason().strip().length());
        return new ChangeUserStatusResult(
                user.id(),
                user.username(),
                previousStatus.name(),
                targetStatus.name());
    }
}
