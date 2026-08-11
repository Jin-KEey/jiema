package com.apistation.auth.internal.application;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class AuthenticatedUserSessionService {

    private final UserRepository userRepository;

    public AuthenticatedUserSessionService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional
    public Optional<AuthenticatedUser> refresh(AuthenticatedUser sessionUser) {
        User user = userRepository.findById(sessionUser.id()).orElse(null);
        if (user == null) {
            return Optional.empty();
        }
        if (sessionUser.authVersion() != user.authVersion()) {
            return Optional.empty();
        }
        if (user.releaseExpiredLock(LocalDateTime.now())) {
            userRepository.save(user);
        }
        if (!user.canLogin()) {
            return Optional.empty();
        }
        return Optional.of(new AuthenticatedUser(
                user.id(),
                user.username(),
                user.nickname(),
                userRepository.findActiveRoleCodes(user.id()),
                user.authVersion()));
    }
}
