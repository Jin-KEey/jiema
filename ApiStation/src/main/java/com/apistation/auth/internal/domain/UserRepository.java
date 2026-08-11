package com.apistation.auth.internal.domain;

import java.util.Optional;
import java.util.Set;

public interface UserRepository {

    boolean existsByUsername(String username);

    Optional<User> findByUsername(String username);

    Optional<User> findById(Long userId);

    User save(User user);

    boolean assignDefaultUserRole(Long userId);

    Set<String> findActiveRoleCodes(Long userId);

    UserSearchResult searchUsers(UserSearchCriteria criteria, int page, int size);
}
