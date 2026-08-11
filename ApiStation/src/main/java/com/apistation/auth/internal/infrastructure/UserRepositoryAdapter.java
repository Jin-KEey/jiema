package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.internal.domain.User;
import com.apistation.auth.internal.domain.UserRepository;
import com.apistation.auth.internal.domain.UserSearchCriteria;
import com.apistation.auth.internal.domain.UserSearchResult;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.util.Locale;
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

    @Override
    public UserSearchResult searchUsers(UserSearchCriteria criteria, int page, int size) {
        Specification<User> specification = visibleUserSpecification();
        if (criteria.keyword() != null) {
            String keyword = "%" + criteria.keyword().toLowerCase(Locale.ROOT) + "%";
            specification = specification.and((root, query, criteriaBuilder) -> criteriaBuilder.or(
                    criteriaBuilder.like(criteriaBuilder.lower(root.get("username")), keyword),
                    criteriaBuilder.like(criteriaBuilder.lower(root.get("nickname")), keyword)));
        }
        if (criteria.status() != null) {
            specification = specification.and((root, query, criteriaBuilder) ->
                    criteriaBuilder.equal(root.get("status"), criteria.status()));
        }
        if (criteria.createdFrom() != null) {
            specification = specification.and((root, query, criteriaBuilder) ->
                    criteriaBuilder.greaterThanOrEqualTo(root.get("createdAt"), criteria.createdFrom()));
        }
        if (criteria.createdTo() != null) {
            specification = specification.and((root, query, criteriaBuilder) ->
                    criteriaBuilder.lessThanOrEqualTo(root.get("createdAt"), criteria.createdTo()));
        }
        var result = jpaUserRepository.findAll(
                specification,
                PageRequest.of(page, size, Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id"))));
        return new UserSearchResult(result.getContent(), result.getTotalElements(), result.getTotalPages());
    }

    private static Specification<User> visibleUserSpecification() {
        return (root, query, criteriaBuilder) -> criteriaBuilder.and(
                criteriaBuilder.isFalse(root.get("deleted")),
                root.get("userType").in(User.UserType.NORMAL, User.UserType.ADMIN));
    }
}
