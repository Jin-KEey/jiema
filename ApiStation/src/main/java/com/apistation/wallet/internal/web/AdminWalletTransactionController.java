package com.apistation.wallet.internal.web;

import com.apistation.common.api.response.ApiResponse;
import com.apistation.wallet.internal.application.WalletTransactionItem;
import com.apistation.wallet.internal.application.WalletTransactionPage;
import com.apistation.wallet.internal.application.WalletTransactionQuery;
import com.apistation.wallet.internal.application.WalletTransactionQueryService;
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
@RequestMapping("/admin-api/wallet/transactions")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@PreAuthorize("hasRole('ADMIN')")
public class AdminWalletTransactionController {

    private final WalletTransactionQueryService queryService;

    public AdminWalletTransactionController(WalletTransactionQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/{transactionNo}")
    public ApiResponse<WalletTransactionItem> get(
            @PathVariable @Size(min = 1, max = 64) String transactionNo) {
        return ApiResponse.success(queryService.get(transactionNo));
    }

    @GetMapping
    public ApiResponse<WalletTransactionPage> search(
            @RequestParam(required = false) @Positive Long userId,
            @RequestParam(required = false) @Positive Long accountId,
            @RequestParam(required = false)
            @Size(min = 3, max = 3)
            @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
            @RequestParam(required = false) @Size(max = 32) String type,
            @RequestParam(required = false) @Size(max = 16) String direction,
            @RequestParam(required = false) @Size(max = 64) String bizNo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(queryService.search(new WalletTransactionQuery(
                userId,
                accountId,
                currency,
                WalletTransactionController.parseType(type),
                WalletTransactionController.parseDirection(direction),
                bizNo,
                page,
                size)));
    }
}
