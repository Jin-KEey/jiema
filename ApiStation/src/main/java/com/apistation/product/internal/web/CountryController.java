package com.apistation.product.internal.web;

import com.apistation.common.api.response.ApiResponse;
import com.apistation.product.internal.application.CountryListItem;
import com.apistation.product.internal.application.CountryQueryService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/countries")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class CountryController {

    private final CountryQueryService countryQueryService;

    public CountryController(CountryQueryService countryQueryService) {
        this.countryQueryService = countryQueryService;
    }

    @GetMapping
    public ApiResponse<List<CountryListItem>> findActive() {
        return ApiResponse.success(countryQueryService.findActive());
    }
}
