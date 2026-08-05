package com.apistation.auth.internal.web;

import com.apistation.auth.api.AuthenticatedUser;

import java.util.Set;

public record CurrentUserResponse(
        Long id,
        String username,
        String nickname,
        Set<String> roles) {

    static CurrentUserResponse from(AuthenticatedUser user) {
        return new CurrentUserResponse(user.id(), user.username(), user.nickname(), user.roles());
    }
}
