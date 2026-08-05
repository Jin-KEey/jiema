package com.apistation.auth.internal.web;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.RegisterUserResult;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class UserRegistrationController {

    private final UserRegistrationService userRegistrationService;

    public UserRegistrationController(UserRegistrationService userRegistrationService) {
        this.userRegistrationService = userRegistrationService;
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<UserRegistrationResponse>> register(
            @Valid @RequestBody UserRegistrationRequest request) {
        RegisterUserResult result = userRegistrationService.register(new RegisterUserCommand(
                request.username(),
                request.password(),
                request.nickname()));
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success(UserRegistrationResponse.from(result)));
    }
}
