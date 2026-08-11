package com.apistation.auth.internal.application;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.internal.domain.LoginAudit;
import com.apistation.auth.internal.domain.LoginAuditRepository;
import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import com.apistation.common.api.error.BusinessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Locale;

@Service
public class UserLoginService {

    private static final int MAXIMUM_FAILED_ATTEMPTS = 5;
    private static final int LOCK_MINUTES = 15;

    private final UserRepository userRepository;
    private final LoginAuditRepository loginAuditRepository;
    private final PasswordEncoder passwordEncoder;
    private final String dummyPasswordHash;

    public UserLoginService(
            UserRepository userRepository,
            LoginAuditRepository loginAuditRepository,
            PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.loginAuditRepository = loginAuditRepository;
        this.passwordEncoder = passwordEncoder;
        this.dummyPasswordHash = passwordEncoder.encode("ApiStation-Dummy-Password-Only-For-Timing-1!");
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public AuthenticatedUser login(LoginCommand command, LoginMetadata metadata) {
        String username = command.username().strip().toLowerCase(Locale.ROOT);
        LocalDateTime now = LocalDateTime.now();
        User user = userRepository.findByUsername(username).orElse(null);

        if (user != null) {
            user.releaseExpiredLock(now);
        }

        String passwordHash = user == null ? dummyPasswordHash : user.passwordHash();
        boolean passwordMatches = passwordEncoder.matches(command.password(), passwordHash);
        if (user == null || !passwordMatches) {
            recordBadCredentials(user, username, now, metadata);
            throw new BusinessException(AuthErrorCode.LOGIN_FAILED);
        }

        if (!user.canLogin()) {
            String result = user.status() == User.UserStatus.LOCKED ? "LOCKED" : "DISABLED";
            loginAuditRepository.save(LoginAudit.failure(
                    user.id(),
                    username,
                    result,
                    "ACCOUNT_UNAVAILABLE",
                    metadata.clientIp(),
                    metadata.userAgent(),
                    metadata.traceId()));
            throw new BusinessException(AuthErrorCode.ACCOUNT_UNAVAILABLE);
        }

        user.recordLoginSuccess(now, metadata.clientIp());
        userRepository.save(user);
        loginAuditRepository.save(LoginAudit.success(
                user.id(),
                username,
                metadata.clientIp(),
                metadata.userAgent(),
                metadata.traceId()));
        return new AuthenticatedUser(
                user.id(),
                user.username(),
                user.nickname(),
                userRepository.findActiveRoleCodes(user.id()),
                user.authVersion());
    }

    private void recordBadCredentials(
            User user,
            String username,
            LocalDateTime now,
            LoginMetadata metadata) {
        if (user != null) {
            user.recordLoginFailure(now, MAXIMUM_FAILED_ATTEMPTS, LOCK_MINUTES);
            userRepository.save(user);
        }
        String result = user != null && user.status() == User.UserStatus.LOCKED
                ? "LOCKED"
                : "FAILED";
        loginAuditRepository.save(LoginAudit.failure(
                user == null ? null : user.id(),
                username,
                result,
                "BAD_CREDENTIALS",
                metadata.clientIp(),
                metadata.userAgent(),
                metadata.traceId()));
    }
}
