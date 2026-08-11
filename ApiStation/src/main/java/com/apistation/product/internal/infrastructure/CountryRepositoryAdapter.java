package com.apistation.product.internal.infrastructure;

import com.apistation.product.internal.domain.Country;
import com.apistation.product.internal.domain.CountryRepository;
import com.apistation.product.internal.domain.CountrySearchCriteria;
import com.apistation.product.internal.domain.CountrySearchResult;
import com.apistation.product.api.CountryStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Repository
class CountryRepositoryAdapter implements CountryRepository {

    private final JpaCountryRepository jpaCountryRepository;
    private final JdbcTemplate jdbcTemplate;

    CountryRepositoryAdapter(JpaCountryRepository jpaCountryRepository, JdbcTemplate jdbcTemplate) {
        this.jpaCountryRepository = jpaCountryRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean existsByCountryCode(String countryCode) {
        return jpaCountryRepository.existsByCountryCode(countryCode);
    }

    @Override
    public Optional<Country> findById(Long countryId) {
        return jpaCountryRepository.findByIdAndDeletedFalse(countryId);
    }

    @Override
    public Optional<Country> findByIdIncludingDeleted(Long countryId) {
        return jpaCountryRepository.findByIdAndDeletedTrue(countryId);
    }

    @Override
    public Country save(Country country) {
        return jpaCountryRepository.saveAndFlush(country);
    }

    @Override
    public void deletePermanently(Country country) {
        jpaCountryRepository.delete(country);
        jpaCountryRepository.flush();
    }

    @Override
    public CountrySearchResult search(CountrySearchCriteria criteria, int page, int size) {
        return search(criteria, page, size, false);
    }

    @Override
    public CountrySearchResult searchDeleted(CountrySearchCriteria criteria, int page, int size) {
        return search(criteria, page, size, true);
    }

    private CountrySearchResult search(
            CountrySearchCriteria criteria, int page, int size, boolean deleted) {
        Specification<Country> specification = (root, query, builder) ->
                deleted ? builder.isTrue(root.get("deleted")) : builder.isFalse(root.get("deleted"));
        if (criteria.status() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("status"), criteria.status()));
        }
        if (criteria.keyword() != null) {
            String pattern = "%" + criteria.keyword().toLowerCase(Locale.ROOT) + "%";
            specification = specification.and((root, query, builder) -> builder.or(
                    builder.like(builder.lower(root.get("countryCode")), pattern),
                    builder.like(builder.lower(root.get("nameCn")), pattern),
                    builder.like(builder.lower(root.get("nameEn")), pattern)));
        }
        Sort sort = Sort.by(Sort.Direction.ASC, "sortNo")
                .and(Sort.by(Sort.Direction.ASC, "id"));
        Page<Country> result = jpaCountryRepository.findAll(
                specification,
                PageRequest.of(page, size, sort));
        return new CountrySearchResult(
                result.getContent(),
                result.getTotalElements(),
                result.getTotalPages());
    }

    @Override
    public List<Country> findActive() {
        return jpaCountryRepository.findAllByStatusAndDeletedFalseOrderBySortNoAscIdAsc(CountryStatus.ACTIVE);
    }

    @Override
    public boolean hasSkuReferences(Long countryId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from product_sku where country_id = ?",
                Integer.class,
                countryId);
        return count != null && count > 0;
    }
}
