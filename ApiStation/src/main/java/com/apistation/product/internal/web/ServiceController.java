package com.apistation.product.internal.web;

import com.apistation.common.api.response.ApiResponse;
import com.apistation.product.internal.application.ServiceListItem;
import com.apistation.product.internal.application.ServiceQueryService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/services")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ServiceController {

    private final ServiceQueryService serviceQueryService;

    public ServiceController(ServiceQueryService serviceQueryService) {
        this.serviceQueryService = serviceQueryService;
    }

    @GetMapping
    public ApiResponse<List<ServiceListItem>> findActive() {
        return ApiResponse.success(serviceQueryService.findActive());
    }
}
