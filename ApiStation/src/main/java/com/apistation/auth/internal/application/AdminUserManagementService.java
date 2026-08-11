package com.apistation.auth.internal.application;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.error.ErrorCode;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Service
public class AdminUserManagementService {

    public static final String USER_CREATE = "USER_CREATE";
    public static final String USER_PROFILE_UPDATE = "USER_PROFILE_UPDATE";
    public static final String USER_PASSWORD_RESET = "USER_PASSWORD_RESET";

    private static final String MODULE = "AUTH";
    private static final String TARGET_TYPE = "USER";

    private final UserRegistrationService registrationService;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final OperationAuditWriter auditWriter;

    public AdminUserManagementService(
            UserRegistrationService registrationService,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            OperationAuditWriter auditWriter) {
        this.registrationService = registrationService;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditWriter = auditWriter;
    }

    @Transactional
    public AdminUserItem create(AdminCreateUserCommand command) {
        validateOperator(command.operatorId());
        String reason = normalizeReason(command.reason());
        String targetId = command.username() == null ? "unknown" : command.username().strip();
        try {
            RegisterUserResult result = registrationService.register(new RegisterUserCommand(
                    command.username(),
                    command.password(),
                    command.nickname()));
            User user = userRepository.findById(result.id())
                    .orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND));
            Map<String, String> details = new LinkedHashMap<>();
            details.put("username", user.username());
            details.put("nickname", nullable(user.nickname()));
            details.put("currentStatus", user.status().name());
            details.put("reason", reason);
            auditWriter.recordSuccess(audit(command.operatorId(), USER_CREATE, user.id().toString(),
                    details, command.clientIp(), command.traceId()));
            return toItem(user);
        } catch (BusinessException exception) {
            auditFailure(command.operatorId(), USER_CREATE, targetId,
                    Map.of("reason", reason), exception.errorCode(), command.clientIp(), command.traceId());
            throw exception;
        }
    }

    @Transactional
    public AdminUserItem updateProfile(AdminUpdateUserProfileCommand command) {
        validateOperator(command.operatorId());
        String reason = normalizeReason(command.reason());
        String nickname = normalizeNickname(command.nickname());
        User user = requireOrdinaryUser(command.targetUserId());
        requireVersion(user, command.version());
        if (java.util.Objects.equals(user.nickname(), nickname)) {
            auditFailure(command.operatorId(), USER_PROFILE_UPDATE, user.id().toString(),
                    Map.of("username", user.username(), "reason", reason),
                    AuthErrorCode.USER_PROFILE_UNCHANGED, command.clientIp(), command.traceId());
            throw new BusinessException(AuthErrorCode.USER_PROFILE_UNCHANGED);
        }
        user.updateNickname(nickname);
        try {
            userRepository.save(user);
        } catch (ObjectOptimisticLockingFailureException exception) {
            auditFailure(command.operatorId(), USER_PROFILE_UPDATE, user.id().toString(),
                    Map.of("username", user.username(), "reason", reason),
                    AuthErrorCode.USER_STATE_CONFLICT, command.clientIp(), command.traceId());
            throw new BusinessException(AuthErrorCode.USER_STATE_CONFLICT);
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("username", user.username());
        details.put("changedFields", "nickname");
        details.put("nickname", nullable(user.nickname()));
        details.put("reason", reason);
        auditWriter.recordSuccess(audit(command.operatorId(), USER_PROFILE_UPDATE, user.id().toString(),
                details, command.clientIp(), command.traceId()));
        return toItem(user);
    }

    @Transactional
    public AdminUserItem resetPassword(AdminResetUserPasswordCommand command) {
        validateOperator(command.operatorId());
        String reason = normalizeReason(command.reason());
        User user = requireOrdinaryUser(command.targetUserId());
        requireVersion(user, command.version());
        if (!PasswordPolicy.isStrong(command.newPassword())) {
            throw new BusinessException(AuthErrorCode.PASSWORD_POLICY_VIOLATION);
        }
        if (passwordEncoder.matches(command.newPassword(), user.passwordHash())) {
            throw new BusinessException(AuthErrorCode.PASSWORD_REUSE_NOT_ALLOWED);
        }
        user.changePasswordHash(passwordEncoder.encode(command.newPassword()));
        try {
            userRepository.save(user);
        } catch (ObjectOptimisticLockingFailureException exception) {
            auditFailure(command.operatorId(), USER_PASSWORD_RESET, user.id().toString(),
                    Map.of("username", user.username(), "reason", reason),
                    AuthErrorCode.USER_STATE_CONFLICT, command.clientIp(), command.traceId());
            throw new BusinessException(AuthErrorCode.USER_STATE_CONFLICT);
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("username", user.username());
        details.put("reason", reason);
        auditWriter.recordSuccess(audit(command.operatorId(), USER_PASSWORD_RESET, user.id().toString(),
                details, command.clientIp(), command.traceId()));
        return toItem(user);
    }

    private User requireOrdinaryUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(AuthErrorCode.USER_NOT_FOUND));
        Set<String> roles = userRepository.findActiveRoleCodes(user.id());
        if (user.userType() != User.UserType.NORMAL || roles.contains("ADMIN")) {
            throw new BusinessException(AuthErrorCode.USER_NOT_MANAGEABLE);
        }
        return user;
    }

    private AdminUserItem toItem(User user) {
        return AdminUserItem.from(user, userRepository.findActiveRoleCodes(user.id()));
    }

    private static void requireVersion(User user, long expectedVersion) {
        if (expectedVersion < 0 || user.version() != expectedVersion) {
            throw new BusinessException(AuthErrorCode.USER_STATE_CONFLICT);
        }
    }

    private static void validateOperator(Long operatorId) {
        if (operatorId == null || operatorId <= 0) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
    }

    private static String normalizeReason(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 255) {
            throw new BusinessException(AuthErrorCode.INVALID_USER_QUERY);
        }
        return value.strip();
    }

    private static String normalizeNickname(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > 64) {
            throw new BusinessException(AuthErrorCode.INVALID_USER_QUERY);
        }
        return normalized;
    }

    private static String nullable(String value) {
        return value == null ? "" : value;
    }

    private void auditFailure(
            Long operatorId,
            String operation,
            String targetId,
            Map<String, String> details,
            ErrorCode errorCode,
            String clientIp,
            String traceId) {
        Map<String, String> controlled = new LinkedHashMap<>(details);
        controlled.put("errorCode", errorCode.code());
        auditWriter.recordFailureSafely(audit(
                operatorId, operation, targetId, controlled, clientIp, traceId));
    }

    private static OperationAuditCommand audit(
            Long operatorId,
            String operation,
            String targetId,
            Map<String, String> details,
            String clientIp,
            String traceId) {
        return new OperationAuditCommand(
                operatorId,
                "ADMIN",
                MODULE,
                operation,
                TARGET_TYPE,
                targetId,
                details,
                clientIp,
                traceId);
    }
}
