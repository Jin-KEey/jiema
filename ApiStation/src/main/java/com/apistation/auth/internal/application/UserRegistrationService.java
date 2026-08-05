package com.apistation.auth.internal.application;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import com.apistation.common.api.error.BusinessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class UserRegistrationService {

    private static final String USERNAME_UNIQUE_CONSTRAINT = "uk_sys_user_username";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserRegistrationService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public RegisterUserResult register(RegisterUserCommand command) {
        String username = normalizeUsername(command.username());
        String nickname = normalizeNickname(command.nickname());

        if (!PasswordPolicy.isStrong(command.password())) {
            throw new BusinessException(AuthErrorCode.PASSWORD_POLICY_VIOLATION);
        }

        if (userRepository.existsByUsername(username)) {
            throw usernameAlreadyExists();
        }

        User user = User.register(username, passwordEncoder.encode(command.password()), nickname);
        try {
            User savedUser = userRepository.save(user);
            if (!userRepository.assignDefaultUserRole(savedUser.id())) {
                throw new IllegalStateException("Active default USER role is unavailable");
            }
            return new RegisterUserResult(
                    savedUser.id(),
                    savedUser.username(),
                    savedUser.nickname(),
                    savedUser.status().name(),
                    savedUser.createdAt());
        } catch (DataIntegrityViolationException exception) {
            if (isUsernameUniqueConstraint(exception)) {
                throw usernameAlreadyExists();
            }
            throw exception;
        }
    }

    private String normalizeUsername(String username) {
        return username.strip().toLowerCase(Locale.ROOT);
    }

    private String normalizeNickname(String nickname) {
        if (nickname == null || nickname.isBlank()) {
            return null;
        }
        return nickname.strip();
    }

    private boolean isUsernameUniqueConstraint(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            String message = current.getMessage();
            if (message != null
                    && message.toLowerCase(Locale.ROOT).contains(USERNAME_UNIQUE_CONSTRAINT)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private BusinessException usernameAlreadyExists() {
        return new BusinessException(AuthErrorCode.USERNAME_ALREADY_EXISTS);
    }
}
