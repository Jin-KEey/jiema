package com.apistation.auth;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import com.apistation.common.api.error.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserRegistrationServiceTests {

    @Mock
    private UserRepository userRepository;

    private UserRegistrationService userRegistrationService;

    @BeforeEach
    void setUp() {
        userRegistrationService = new UserRegistrationService(
                userRepository,
                PasswordEncoderFactories.createDelegatingPasswordEncoder());
    }

    @Test
    void databaseUsernameConstraintRaceReturnsStableBusinessError() {
        when(userRepository.existsByUsername("race_user")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenThrow(new DataIntegrityViolationException(
                "duplicate username",
                new IllegalStateException("constraint uk_sys_user_username violated")));

        BusinessException exception = assertThrows(BusinessException.class, () ->
                userRegistrationService.register(new RegisterUserCommand(
                        "Race_User",
                        "StrongPass123!",
                        null)));

        assertEquals(AuthErrorCode.USERNAME_ALREADY_EXISTS, exception.errorCode());
    }
}
