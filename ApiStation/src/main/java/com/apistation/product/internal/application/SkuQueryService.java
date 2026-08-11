package com.apistation.product.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.internal.domain.ProductSku;
import com.apistation.product.internal.domain.ProductSkuRepository;
import com.apistation.product.internal.domain.ProductSkuSearchCriteria;
import com.apistation.product.internal.domain.ProductSkuSearchResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SkuQueryService {

    private final ProductSkuRepository productSkuRepository;

    public SkuQueryService(ProductSkuRepository productSkuRepository) {
        this.productSkuRepository = productSkuRepository;
    }

    @Transactional(readOnly = true)
    public SkuItem get(Long skuId) {
        return SkuItem.from(requireSku(skuId));
    }

    @Transactional(readOnly = true)
    public SkuPage search(SkuQuery query) {
        validateQuery(query.countryId(), query.serviceId(), query.page(), query.size());
        ProductSkuSearchResult result = productSkuRepository.search(
                new ProductSkuSearchCriteria(
                        normalizeOptional(query.keyword()),
                        query.status(),
                        query.countryId(),
                        query.serviceId()),
                query.page(),
                query.size());
        return new SkuPage(
                result.items().stream().map(SkuItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    @Transactional(readOnly = true)
    public SkuPage searchDeleted(SkuQuery query) {
        validateQuery(query.countryId(), query.serviceId(), query.page(), query.size());
        ProductSkuSearchResult result = productSkuRepository.searchDeleted(
                new ProductSkuSearchCriteria(
                        normalizeOptional(query.keyword()),
                        query.status(),
                        query.countryId(),
                        query.serviceId()),
                query.page(),
                query.size());
        return new SkuPage(
                result.items().stream().map(SkuItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    @Transactional(readOnly = true)
    public ProductPage searchSellable(Long countryId, Long serviceId, int page, int size) {
        validateQuery(countryId, serviceId, page, size);
        ProductSkuSearchResult result = productSkuRepository.searchSellable(
                countryId, serviceId, page, size);
        return new ProductPage(
                result.items().stream().map(ProductListItem::from).toList(),
                page,
                size,
                result.totalElements(),
                result.totalPages());
    }

    private ProductSku requireSku(Long skuId) {
        return productSkuRepository.findById(skuId)
                .orElseThrow(() -> new BusinessException(ProductErrorCode.SKU_NOT_FOUND));
    }

    private static void validateQuery(Long countryId, Long serviceId, int page, int size) {
        if (page < 0 || size < 1 || size > 100
                || countryId != null && countryId <= 0
                || serviceId != null && serviceId <= 0) {
            throw new BusinessException(ProductErrorCode.INVALID_SKU_QUERY);
        }
    }

    private static String normalizeOptional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
