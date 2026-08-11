package com.apistation.product.internal.application;

import com.apistation.product.api.CountryStatus;
import com.apistation.product.api.ProductSkuIdentity;
import com.apistation.product.api.ProductSkuIdentityReader;
import com.apistation.product.api.SellableProductCatalog;
import com.apistation.product.api.SellableProductPage;
import com.apistation.product.api.SellableProductQuery;
import com.apistation.product.api.SellableProductReader;
import com.apistation.product.api.SellableProductSnapshot;
import com.apistation.product.api.SellableProductView;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.api.SkuStatus;
import com.apistation.product.internal.domain.ProductSku;
import com.apistation.product.internal.domain.ProductSkuRepository;
import com.apistation.product.internal.domain.ProductSkuSearchResult;
import com.apistation.product.internal.domain.SellableProductSearchCriteria;
import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.ProductErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class SellableProductCatalogService
        implements SellableProductCatalog, SellableProductReader, ProductSkuIdentityReader {

    private static final Pattern COUNTRY_CODE = Pattern.compile(
            "[A-Z0-9][A-Z0-9_-]{1,7}");
    private static final Pattern GENERAL_CODE = Pattern.compile(
            "[A-Z0-9][A-Z0-9_-]{1,63}");
    private static final Pattern SKU_CODE = Pattern.compile(
            "[A-Z0-9][A-Z0-9_-]{1,95}");
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");

    private final ProductSkuRepository productSkuRepository;

    public SellableProductCatalogService(ProductSkuRepository productSkuRepository) {
        this.productSkuRepository = productSkuRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<SellableProductSnapshot> findSellableById(Long skuId) {
        if (skuId == null || skuId <= 0) {
            return Optional.empty();
        }
        return productSkuRepository.findById(skuId)
                .filter(SellableProductCatalogService::isSellable)
                .map(SellableProductCatalogService::toSnapshot);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ProductSkuIdentity> findByCode(String skuCode) {
        String normalizedSkuCode = normalize(skuCode);
        if (normalizedSkuCode == null || !SKU_CODE.matcher(normalizedSkuCode).matches()) {
            return Optional.empty();
        }
        return productSkuRepository.findBySkuCode(normalizedSkuCode)
                .map(sku -> new ProductSkuIdentity(sku.id(), sku.skuCode()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ProductSkuIdentity> findById(Long skuId) {
        if (skuId == null || skuId <= 0) {
            return Optional.empty();
        }
        return productSkuRepository.findById(skuId)
                .map(sku -> new ProductSkuIdentity(sku.id(), sku.skuCode()));
    }

    @Override
    @Transactional(readOnly = true)
    public SellableProductView getSellableByCode(String skuCode) {
        String normalizedSkuCode = normalizeRequired(skuCode, SKU_CODE);
        return productSkuRepository.findBySkuCode(normalizedSkuCode)
                .filter(SellableProductCatalogService::isSellable)
                .map(SellableProductCatalogService::toView)
                .orElseThrow(() -> new BusinessException(ProductErrorCode.SKU_NOT_FOUND));
    }

    @Override
    @Transactional(readOnly = true)
    public SellableProductPage searchSellable(SellableProductQuery query) {
        if (query == null || query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw invalidQuery();
        }
        SellableProductSearchCriteria criteria = new SellableProductSearchCriteria(
                normalizeOptional(query.countryCode(), COUNTRY_CODE),
                normalizeOptional(query.serviceCode(), GENERAL_CODE),
                normalizeOptional(query.operatorCode(), GENERAL_CODE),
                normalizeOptional(query.currency(), CURRENCY));
        ProductSkuSearchResult result = productSkuRepository.searchSellable(
                criteria, query.page(), query.size());
        return new SellableProductPage(
                result.items().stream()
                        .map(SellableProductCatalogService::toView)
                        .toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    private static boolean isSellable(ProductSku sku) {
        return !sku.isDeleted()
                && sku.status() == SkuStatus.ACTIVE
                && !sku.country().isDeleted()
                && sku.country().status() == CountryStatus.ACTIVE
                && !sku.serviceProject().isDeleted()
                && sku.serviceProject().status() == ServiceStatus.ACTIVE;
    }

    private static SellableProductSnapshot toSnapshot(ProductSku sku) {
        return new SellableProductSnapshot(
                sku.id(),
                sku.skuCode(),
                sku.country().countryCode(),
                sku.country().nameCn(),
                sku.serviceProject().serviceCode(),
                sku.serviceProject().serviceName(),
                sku.operatorCode(),
                sku.salePrice(),
                sku.currency(),
                sku.validitySeconds(),
                sku.dailyLimitPerUser(),
                sku.productType());
    }

    private static SellableProductView toView(ProductSku sku) {
        return new SellableProductView(
                sku.skuCode(),
                sku.country().countryCode(),
                sku.country().nameCn(),
                sku.serviceProject().serviceCode(),
                sku.serviceProject().serviceName(),
                sku.operatorCode(),
                sku.salePrice(),
                sku.currency(),
                sku.validitySeconds(),
                sku.dailyLimitPerUser(),
                sku.productType());
    }

    private static String normalizeRequired(String value, Pattern pattern) {
        String normalized = normalize(value);
        if (normalized == null || !pattern.matcher(normalized).matches()) {
            throw invalidQuery();
        }
        return normalized;
    }

    private static String normalizeOptional(String value, Pattern pattern) {
        String normalized = normalize(value);
        if (normalized == null) {
            return null;
        }
        if (!pattern.matcher(normalized).matches()) {
            throw invalidQuery();
        }
        return normalized;
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip().toUpperCase(Locale.ROOT);
    }

    private static BusinessException invalidQuery() {
        return new BusinessException(ProductErrorCode.INVALID_SKU_QUERY);
    }
}
