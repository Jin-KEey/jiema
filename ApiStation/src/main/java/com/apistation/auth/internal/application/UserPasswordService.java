package com.apistation.auth.internal.application;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import com.apistation.common.api.error.BusinessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserPasswordService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserPasswordService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public void changePassword(ChangePasswordCommand command) {
        User user = userRepository.findById(command.userId())
                .orElseThrow(() -> new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED));
        if (!user.canLogin()) {
            throw new BusinessException(AuthErrorCode.ACCOUNT_UNAVAILABLE);
        }
        if (!passwordEncoder.matches(command.currentPassword(), user.passwordHash())) {
            throw new BusinessException(AuthErrorCode.CURRENT_PASSWORD_INCORRECT);
        }
        if (!PasswordPolicy.isStrong(command.newPassword())) {
            throw new BusinessException(AuthErrorCode.PASSWORD_POLICY_VIOLATION);
        }
        if (passwordEncoder.matches(command.newPassword(), user.passwordHash())) {
            throw new BusinessException(AuthErrorCode.PASSWORD_REUSE_NOT_ALLOWED);
        }

        user.changePasswordHash(passwordEncoder.encode(command.newPassword()));
        userRepository.save(user);
    }
}
