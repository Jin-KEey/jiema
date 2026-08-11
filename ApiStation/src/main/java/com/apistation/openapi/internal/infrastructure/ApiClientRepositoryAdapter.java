package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.api.ApiClientStatus;
import com.apistation.openapi.internal.domain.ApiClient;
import com.apistation.openapi.internal.domain.ApiClientRepository;
import com.apistation.openapi.internal.domain.ApiClientSearchCriteria;
import com.apistation.openapi.internal.domain.ApiClientSearchResult;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.util.Locale;
import java.util.Optional;

@Repository
class ApiClientRepositoryAdapter implements ApiClientRepository {

    private final JpaApiClientRepository repository;

    ApiClientRepositoryAdapter(JpaApiClientRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<ApiClient> findByClientId(String clientId) {
        return repository.findByClientId(clientId);
    }

    @Override
    public Optional<ApiClient> findByClientIdAndUserId(String clientId, Long userId) {
        return repository.findByClientIdAndUserId(clientId, userId);
    }

    @Override
    public ApiClient save(ApiClient client) {
        return repository.saveAndFlush(client);
    }

    @Override
    public ApiClientSearchResult search(ApiClientSearchCriteria criteria, int page, int size) {
        Specification<ApiClient> specification = (root, query, builder) -> builder.conjunction();
        if (criteria.userId() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("userId"), criteria.userId()));
        }
        if (criteria.keyword() != null) {
            String pattern = "%" + criteria.keyword().toLowerCase(Locale.ROOT) + "%";
            specification = specification.and((root, query, builder) -> builder.or(
                    builder.like(builder.lower(root.get("clientId")), pattern),
                    builder.like(builder.lower(root.get("clientName")), pattern)));
        }
        if (criteria.status() != null) {
            specification = specification.and(statusSpecification(criteria));
        }
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt")
                .and(Sort.by(Sort.Direction.DESC, "id"));
        Page<ApiClient> result = repository.findAll(
                specification,
                PageRequest.of(page, size, sort));
        return new ApiClientSearchResult(
                result.getContent(), result.getTotalElements(), result.getTotalPages());
    }

    private static Specification<ApiClient> statusSpecification(ApiClientSearchCriteria criteria) {
        return (root, query, builder) -> {
            if (criteria.status() == ApiClientStatus.ACTIVE) {
                return builder.and(
                        builder.equal(root.get("status"), ApiClientStatus.ACTIVE),
                        builder.or(
                                builder.isNull(root.get("expiresAt")),
                                builder.greaterThan(root.get("expiresAt"), criteria.now())));
            }
            if (criteria.status() == ApiClientStatus.EXPIRED) {
                Predicate storedExpired = builder.equal(root.get("status"), ApiClientStatus.EXPIRED);
                Predicate elapsed = builder.and(
                        builder.equal(root.get("status"), ApiClientStatus.ACTIVE),
                        builder.isNotNull(root.get("expiresAt")),
                        builder.lessThanOrEqualTo(root.get("expiresAt"), criteria.now()));
                return builder.or(storedExpired, elapsed);
            }
            return builder.equal(root.get("status"), criteria.status());
        };
    }
}
