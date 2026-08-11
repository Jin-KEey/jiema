package com.apistation.auth.api;

import java.io.Serializable;
import java.util.Objects;
import java.util.Set;

public record AuthenticatedUser(
        Long id,
        String username,
        String nickname,
        Set<String> roles,
        long authVersion) implements Serializable {

    public AuthenticatedUser {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(username, "username must not be null");
        roles = roles == null ? Set.of() : Set.copyOf(roles);
    }
}
