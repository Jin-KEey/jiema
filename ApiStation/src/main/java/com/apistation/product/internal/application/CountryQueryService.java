package com.apistation.product.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.internal.domain.Country;
import com.apistation.product.internal.domain.CountryRepository;
import com.apistation.product.internal.domain.CountrySearchCriteria;
import com.apistation.product.internal.domain.CountrySearchResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CountryQueryService {

    private final CountryRepository countryRepository;

    public CountryQueryService(CountryRepository countryRepository) {
        this.countryRepository = countryRepository;
    }

    @Transactional(readOnly = true)
    public CountryItem get(Long countryId) {
        return CountryItem.from(requireCountry(countryId));
    }

    @Transactional(readOnly = true)
    public CountryPage search(CountryQuery query) {
        if (query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw new BusinessException(ProductErrorCode.INVALID_COUNTRY_QUERY);
        }
        String keyword = normalizeOptional(query.keyword());
        CountrySearchResult result = countryRepository.search(
                new CountrySearchCriteria(keyword, query.status()),
                query.page(),
                query.size());
        return new CountryPage(
                result.items().stream().map(CountryItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    @Transactional(readOnly = true)
    public CountryPage searchDeleted(CountryQuery query) {
        if (query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw new BusinessException(ProductErrorCode.INVALID_COUNTRY_QUERY);
        }
        String keyword = normalizeOptional(query.keyword());
        CountrySearchResult result = countryRepository.searchDeleted(
                new CountrySearchCriteria(keyword, query.status()),
                query.page(),
                query.size());
        return new CountryPage(
                result.items().stream().map(CountryItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    @Transactional(readOnly = true)
    public List<CountryListItem> findActive() {
        return countryRepository.findActive().stream().map(CountryListItem::from).toList();
    }

    private Country requireCountry(Long countryId) {
        return countryRepository.findById(countryId)
                .orElseThrow(() -> new BusinessException(ProductErrorCode.COUNTRY_NOT_FOUND));
    }

    private static String normalizeOptional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
