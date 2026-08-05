package com.apistation.product.internal.web;

import com.apistation.common.api.response.ApiResponse;
import com.apistation.product.internal.application.ProductPage;
import com.apistation.product.internal.application.SkuQueryService;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/products")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ProductController {

    private final SkuQueryService skuQueryService;

    public ProductController(SkuQueryService skuQueryService) {
        this.skuQueryService = skuQueryService;
    }

    @GetMapping
    public ApiResponse<ProductPage> searchSellable(
            @RequestParam(required = false) @Positive Long countryId,
            @RequestParam(required = false) @Positive Long serviceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(skuQueryService.searchSellable(countryId, serviceId, page, size));
    }
}
