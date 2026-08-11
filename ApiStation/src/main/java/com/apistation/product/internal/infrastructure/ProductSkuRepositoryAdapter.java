package com.apistation.product.internal.infrastructure;

import com.apistation.product.api.CountryStatus;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.api.SkuStatus;
import com.apistation.product.api.ProductSkuTypeReader;
import com.apistation.product.internal.domain.ProductSku;
import com.apistation.product.internal.domain.ProductSkuRepository;
import com.apistation.product.internal.domain.ProductSkuSearchCriteria;
import com.apistation.product.internal.domain.ProductSkuSearchResult;
import com.apistation.product.internal.domain.SellableProductSearchCriteria;
import com.apistation.product.internal.domain.SkuDependencyImpact;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Locale;
import java.util.Optional;

@Repository
class ProductSkuRepositoryAdapter implements ProductSkuRepository, ProductSkuTypeReader {

    private static final Sort STABLE_SORT = Sort.by(Sort.Direction.ASC, "sortNo")
            .and(Sort.by(Sort.Direction.ASC, "id"));

    private final JpaProductSkuRepository jpaRepository;
    private final JdbcTemplate jdbcTemplate;

    ProductSkuRepositoryAdapter(JpaProductSkuRepository jpaRepository, JdbcTemplate jdbcTemplate) {
        this.jpaRepository = jpaRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean existsBySkuCode(String skuCode) {
        return jpaRepository.existsBySkuCode(skuCode);
    }

    @Override
    public boolean existsByDimension(
            Long countryId,
            Long serviceId,
            String operatorCode,
            String currency) {
        return jpaRepository.existsByCountry_IdAndServiceProject_IdAndOperatorCodeAndCurrency(
                countryId, serviceId, operatorCode, currency);
    }

    @Override
    public Optional<ProductSku> findById(Long skuId) {
        return jpaRepository.findByIdAndDeletedFalse(skuId);
    }

    @Override
    public Optional<com.apistation.product.api.ProductType> findProductTypeById(Long skuId) {
        return jpaRepository.findByIdAndDeletedFalse(skuId).map(ProductSku::productType);
    }

    @Override
    public Optional<ProductSku> findByIdIncludingDeleted(Long skuId) {
        return jpaRepository.findByIdAndDeletedTrue(skuId);
    }

    @Override
    public Optional<ProductSku> findBySkuCode(String skuCode) {
        return jpaRepository.findBySkuCodeAndDeletedFalse(skuCode);
    }

    @Override
    public ProductSku save(ProductSku productSku) {
        return jpaRepository.saveAndFlush(productSku);
    }

    @Override
    public SkuDependencyImpact deactivateDependencies(Long skuId) {
        int providerMappings = jdbcTemplate.update(
                "update provider_product_mapping "
                        + "set status = 'INACTIVE', version = version + 1, updated_at = current_timestamp "
                        + "where product_sku_id = ? and status <> 'INACTIVE'",
                skuId);
        int routeRules = jdbcTemplate.update(
                "update provider_route_rule "
                        + "set status = 'INACTIVE', version = version + 1, updated_at = current_timestamp "
                        + "where product_sku_id = ? and status <> 'INACTIVE'",
                skuId);
        return new SkuDependencyImpact(providerMappings, routeRules);
    }

    @Override
    public SkuDependencyImpact deletePermanently(ProductSku productSku) {
        int routeRules = jdbcTemplate.update(
                "delete from provider_route_rule where product_sku_id = ?",
                productSku.id());
        int providerMappings = jdbcTemplate.update(
                "delete from provider_product_mapping where product_sku_id = ?",
                productSku.id());
        jpaRepository.delete(productSku);
        jpaRepository.flush();
        return new SkuDependencyImpact(providerMappings, routeRules);
    }

    @Override
    public ProductSkuSearchResult search(
            ProductSkuSearchCriteria criteria,
            int page,
            int size) {
        return search(criteria, page, size, false);
    }

    @Override
    public ProductSkuSearchResult searchDeleted(
            ProductSkuSearchCriteria criteria,
            int page,
            int size) {
        return search(criteria, page, size, true);
    }

    private ProductSkuSearchResult search(
            ProductSkuSearchCriteria criteria,
            int page,
            int size,
            boolean deleted) {
        Specification<ProductSku> specification = deleted ? deleted() : notDeleted();
        if (criteria.status() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("status"), criteria.status()));
        }
        if (criteria.countryId() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("country").get("id"), criteria.countryId()));
        }
        if (criteria.serviceId() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("serviceProject").get("id"), criteria.serviceId()));
        }
        if (criteria.keyword() != null) {
            String pattern = "%" + criteria.keyword().toLowerCase(Locale.ROOT) + "%";
            specification = specification.and((root, query, builder) -> builder.or(
                    builder.like(builder.lower(root.get("skuCode")), pattern),
                    builder.like(builder.lower(root.get("operatorCode")), pattern),
                    builder.like(builder.lower(root.get("currency")), pattern),
                    builder.like(builder.lower(root.get("country").get("countryCode")), pattern),
                    builder.like(builder.lower(root.get("country").get("nameCn")), pattern),
                    builder.like(builder.lower(root.get("serviceProject").get("serviceCode")), pattern),
                    builder.like(builder.lower(root.get("serviceProject").get("serviceName")), pattern)));
        }
        return page(specification, page, size);
    }

    @Override
    public ProductSkuSearchResult searchSellable(
            Long countryId,
            Long serviceId,
            int page,
            int size) {
        Specification<ProductSku> specification = sellable();
        if (countryId != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("country").get("id"), countryId));
        }
        if (serviceId != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("serviceProject").get("id"), serviceId));
        }
        return page(specification, page, size);
    }

    @Override
    public ProductSkuSearchResult searchSellable(
            SellableProductSearchCriteria criteria,
            int page,
            int size) {
        Specification<ProductSku> specification = sellable();
        if (criteria.countryCode() != null) {
            specification = specification.and((root, query, builder) -> builder.equal(
                    root.get("country").get("countryCode"), criteria.countryCode()));
        }
        if (criteria.serviceCode() != null) {
            specification = specification.and((root, query, builder) -> builder.equal(
                    root.get("serviceProject").get("serviceCode"), criteria.serviceCode()));
        }
        if (criteria.operatorCode() != null) {
            specification = specification.and((root, query, builder) -> builder.equal(
                    root.get("operatorCode"), criteria.operatorCode()));
        }
        if (criteria.currency() != null) {
            specification = specification.and((root, query, builder) -> builder.equal(
                    root.get("currency"), criteria.currency()));
        }
        return page(specification, page, size);
    }

    @Override
    public boolean hasOrderReferences(Long skuId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from sms_order where product_sku_id = ?",
                Integer.class,
                skuId);
        return count != null && count > 0;
    }

    private ProductSkuSearchResult page(
            Specification<ProductSku> specification,
            int page,
            int size) {
        Page<ProductSku> result = jpaRepository.findAll(
                specification,
                PageRequest.of(page, size, STABLE_SORT));
        return new ProductSkuSearchResult(
                result.getContent(), result.getTotalElements(), result.getTotalPages());
    }

    private static Specification<ProductSku> notDeleted() {
        return (root, query, builder) -> builder.isFalse(root.get("deleted"));
    }

    private static Specification<ProductSku> deleted() {
        return (root, query, builder) -> builder.isTrue(root.get("deleted"));
    }

    private static Specification<ProductSku> sellable() {
        return notDeleted()
                .and((root, query, builder) -> builder.equal(
                        root.get("status"), SkuStatus.ACTIVE))
                .and((root, query, builder) -> builder.equal(
                        root.get("country").get("status"), CountryStatus.ACTIVE))
                .and((root, query, builder) -> builder.isFalse(
                        root.get("country").get("deleted")))
                .and((root, query, builder) -> builder.equal(
                        root.get("serviceProject").get("status"), ServiceStatus.ACTIVE))
                .and((root, query, builder) -> builder.isFalse(
                        root.get("serviceProject").get("deleted")));
    }
}
