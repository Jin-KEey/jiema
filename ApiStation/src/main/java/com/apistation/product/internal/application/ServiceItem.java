package com.apistation.product.internal.application;

import com.apistation.product.api.ServiceStatus;
import com.apistation.product.internal.domain.ServiceProject;

import java.time.LocalDateTime;

public record ServiceItem(
        Long id,
        String serviceCode,
        String serviceName,
        String platformName,
        String description,
        String iconUrl,
        int sortNo,
        ServiceStatus status,
        long version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    static ServiceItem from(ServiceProject serviceProject) {
        return new ServiceItem(
                serviceProject.id(),
                serviceProject.serviceCode(),
                serviceProject.serviceName(),
                serviceProject.platformName(),
                serviceProject.description(),
                serviceProject.iconUrl(),
                serviceProject.sortNo(),
                serviceProject.status(),
                serviceProject.version(),
                serviceProject.createdAt(),
                serviceProject.updatedAt());
    }
}
