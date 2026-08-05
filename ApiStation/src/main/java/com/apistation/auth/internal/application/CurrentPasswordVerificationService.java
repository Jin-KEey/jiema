package com.apistation.auth.internal.application;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.CurrentPasswordVerifier;
import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import com.apistation.common.api.error.BusinessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CurrentPasswordVerificationService implements CurrentPasswordVerifier {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public CurrentPasswordVerificationService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional(readOnly = true)
    public void verify(Long userId, String currentPassword) {
        if (userId == null || currentPassword == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED));
        if (!user.canLogin()) {
            throw new BusinessException(AuthErrorCode.ACCOUNT_UNAVAILABLE);
        }
        if (!passwordEncoder.matches(currentPassword, user.passwordHash())) {
            throw new BusinessException(AuthErrorCode.CURRENT_PASSWORD_INCORRECT);
        }
    }
}
