package com.apistation.wallet.internal.web;

import com.apistation.common.api.response.ApiResponse;
import com.apistation.wallet.internal.application.WalletRechargeItem;
import com.apistation.wallet.internal.application.WalletRechargePage;
import com.apistation.wallet.internal.application.WalletRechargeQuery;
import com.apistation.wallet.internal.application.WalletRechargeQueryService;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/admin-api/wallet/recharges")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@PreAuthorize("hasRole('ADMIN')")
public class AdminWalletRechargeController {

    private final WalletRechargeQueryService queryService;

    public AdminWalletRechargeController(WalletRechargeQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/{rechargeNo}")
    public ApiResponse<WalletRechargeItem> get(
            @PathVariable @Size(min = 1, max = 64) String rechargeNo) {
        return ApiResponse.success(queryService.get(rechargeNo));
    }

    @GetMapping
    public ApiResponse<WalletRechargePage> search(
            @RequestParam(required = false) @Positive Long userId,
            @RequestParam(required = false) @Positive Long accountId,
            @RequestParam(required = false)
            @Size(min = 3, max = 3)
            @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
            @RequestParam(required = false) @Size(max = 32) String channel,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(queryService.search(new WalletRechargeQuery(
                userId,
                accountId,
                currency,
                WalletRechargeController.parseChannel(channel),
                WalletRechargeController.parseStatus(status),
                page,
                size)));
    }
}
