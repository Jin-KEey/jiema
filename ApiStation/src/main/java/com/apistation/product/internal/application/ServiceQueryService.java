package com.apistation.product.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.internal.domain.ServiceProject;
import com.apistation.product.internal.domain.ServiceProjectRepository;
import com.apistation.product.internal.domain.ServiceProjectSearchCriteria;
import com.apistation.product.internal.domain.ServiceProjectSearchResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ServiceQueryService {

    private final ServiceProjectRepository serviceProjectRepository;

    public ServiceQueryService(ServiceProjectRepository serviceProjectRepository) {
        this.serviceProjectRepository = serviceProjectRepository;
    }

    @Transactional(readOnly = true)
    public ServiceItem get(Long serviceId) {
        return ServiceItem.from(requireService(serviceId));
    }

    @Transactional(readOnly = true)
    public ServicePage search(ServiceQuery query) {
        if (query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw new BusinessException(ProductErrorCode.INVALID_SERVICE_QUERY);
        }
        String keyword = normalizeOptional(query.keyword());
        ServiceProjectSearchResult result = serviceProjectRepository.search(
                new ServiceProjectSearchCriteria(keyword, query.status()),
                query.page(),
                query.size());
        return new ServicePage(
                result.items().stream().map(ServiceItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    @Transactional(readOnly = true)
    public ServicePage searchDeleted(ServiceQuery query) {
        if (query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw new BusinessException(ProductErrorCode.INVALID_SERVICE_QUERY);
        }
        String keyword = normalizeOptional(query.keyword());
        ServiceProjectSearchResult result = serviceProjectRepository.searchDeleted(
                new ServiceProjectSearchCriteria(keyword, query.status()),
                query.page(),
                query.size());
        return new ServicePage(
                result.items().stream().map(ServiceItem::from).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    @Transactional(readOnly = true)
    public List<ServiceListItem> findActive() {
        return serviceProjectRepository.findActive().stream().map(ServiceListItem::from).toList();
    }

    private ServiceProject requireService(Long serviceId) {
        return serviceProjectRepository.findById(serviceId)
                .orElseThrow(() -> new BusinessException(ProductErrorCode.SERVICE_NOT_FOUND));
    }

    private static String normalizeOptional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
