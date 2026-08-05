package com.apistation.product.internal.application;

import com.apistation.product.internal.domain.ServiceProject;

public record ServiceListItem(
        Long id,
        String serviceCode,
        String serviceName,
        String platformName,
        String description,
        String iconUrl) {

    static ServiceListItem from(ServiceProject serviceProject) {
        return new ServiceListItem(
                serviceProject.id(),
                serviceProject.serviceCode(),
                serviceProject.serviceName(),
                serviceProject.platformName(),
                serviceProject.description(),
                serviceProject.iconUrl());
    }
}
