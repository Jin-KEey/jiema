package com.apistation.order.internal.web;

import com.apistation.common.api.response.ApiResponse;
import com.apistation.order.internal.application.AdminOrderStatusHistoryPage;
import com.apistation.order.internal.application.OrderPage;
import com.apistation.order.internal.application.OrderQuery;
import com.apistation.order.internal.application.OrderQueryService;
import com.apistation.order.internal.application.OrderStatusHistoryQueryService;
import com.apistation.order.internal.application.OrderView;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

@Validated
@RestController
@RequestMapping("/admin-api/orders")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@PreAuthorize("hasRole('ADMIN')")
public class AdminOrderController {

    private final OrderQueryService orderQueryService;
    private final OrderStatusHistoryQueryService orderStatusHistoryQueryService;

    public AdminOrderController(
            OrderQueryService orderQueryService,
            OrderStatusHistoryQueryService orderStatusHistoryQueryService) {
        this.orderQueryService = orderQueryService;
        this.orderStatusHistoryQueryService = orderStatusHistoryQueryService;
    }

    @GetMapping("/{orderNo}")
    public ApiResponse<OrderView> get(
            @PathVariable @Size(min = 1, max = 64) String orderNo) {
        return ApiResponse.success(orderQueryService.get(orderNo));
    }

    @GetMapping("/{orderNo}/history")
    public ApiResponse<AdminOrderStatusHistoryPage> getHistory(
            @PathVariable @Size(min = 1, max = 64) String orderNo,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(orderStatusHistoryQueryService.get(orderNo, page, size));
    }

    @GetMapping
    public ApiResponse<OrderPage> search(
            @RequestParam(required = false) @Positive Long userId,
            @RequestParam(required = false) @Positive Long skuId,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(required = false) @Size(max = 64) String orderNo,
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime createdFrom,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime createdTo,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(orderQueryService.search(new OrderQuery(
                userId,
                skuId,
                OrderController.parseStatus(status),
                orderNo,
                keyword,
                createdFrom,
                createdTo,
                page,
                size)));
    }
}
