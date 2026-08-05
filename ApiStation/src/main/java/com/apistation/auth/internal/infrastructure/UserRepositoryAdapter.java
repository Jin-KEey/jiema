package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.Set;

@Repository
class UserRepositoryAdapter implements UserRepository {

    private static final String DEFAULT_USER_ROLE = "USER";
    private static final String ACTIVE_STATUS = "ACTIVE";

    private final JpaUserRepository jpaUserRepository;
    private final JpaRoleRepository jpaRoleRepository;
    private final JpaUserRoleRepository jpaUserRoleRepository;

    UserRepositoryAdapter(
            JpaUserRepository jpaUserRepository,
            JpaRoleRepository jpaRoleRepository,
            JpaUserRoleRepository jpaUserRoleRepository) {
        this.jpaUserRepository = jpaUserRepository;
        this.jpaRoleRepository = jpaRoleRepository;
        this.jpaUserRoleRepository = jpaUserRoleRepository;
    }

    @Override
    public boolean existsByUsername(String username) {
        return jpaUserRepository.existsByUsername(username);
    }

    @Override
    public Optional<User> findByUsername(String username) {
        return jpaUserRepository.findByUsernameAndDeletedFalse(username);
    }

    @Override
    public Optional<User> findById(Long userId) {
        return jpaUserRepository.findByIdAndDeletedFalse(userId);
    }

    @Override
    public User save(User user) {
        return jpaUserRepository.saveAndFlush(user);
    }

    @Override
    public boolean assignDefaultUserRole(Long userId) {
        return jpaRoleRepository.findByRoleCodeAndStatus(DEFAULT_USER_ROLE, ACTIVE_STATUS)
                .map(role -> {
                    jpaUserRoleRepository.saveAndFlush(new UserRoleJpaEntity(userId, role.id()));
                    return true;
                })
                .orElse(false);
    }

    @Override
    public Set<String> findActiveRoleCodes(Long userId) {
        return Set.copyOf(jpaRoleRepository.findActiveRoleCodesByUserId(userId));
    }
}
