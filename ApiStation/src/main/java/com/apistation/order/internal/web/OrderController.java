package com.apistation.order.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.CancelOrderCommand;
import com.apistation.order.internal.application.CancelOrderResult;
import com.apistation.order.internal.application.OrderCancellationService;
import com.apistation.order.internal.application.OrderCreationService;
import com.apistation.order.internal.application.OrderItem;
import com.apistation.order.internal.application.OrderPage;
import com.apistation.order.internal.application.OrderQuery;
import com.apistation.order.internal.application.OrderQueryService;
import com.apistation.order.internal.application.OrderStatusHistoryPage;
import com.apistation.order.internal.application.OrderStatusHistoryQueryService;
import com.apistation.order.internal.application.OrderView;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Locale;

@Validated
@RestController
@RequestMapping("/api/orders")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class OrderController {

    private final OrderCreationService orderCreationService;
    private final OrderCancellationService orderCancellationService;
    private final OrderQueryService orderQueryService;
    private final OrderStatusHistoryQueryService orderStatusHistoryQueryService;

    public OrderController(
            OrderCreationService orderCreationService,
            OrderCancellationService orderCancellationService,
            OrderQueryService orderQueryService,
            OrderStatusHistoryQueryService orderStatusHistoryQueryService) {
        this.orderCreationService = orderCreationService;
        this.orderCancellationService = orderCancellationService;
        this.orderQueryService = orderQueryService;
        this.orderStatusHistoryQueryService = orderStatusHistoryQueryService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<OrderItem>> create(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody OrderCreateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredUser = requireUser(user);
        CreateOrderResult result = orderCreationService.create(new CreateOrderCommand(
                requiredUser.id(),
                request.skuId(),
                request.idempotencyKey(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId"),
                request.receptionKeyword()));
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(ApiResponse.success(result.order()));
    }

    @PostMapping("/{orderNo}/cancel")
    public ApiResponse<OrderView> cancel(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable @Size(min = 1, max = 64) String orderNo,
            @Valid @RequestBody OrderCancelRequest request) {
        AuthenticatedUser requiredUser = requireUser(user);
        CancelOrderResult result = orderCancellationService.cancel(new CancelOrderCommand(
                requiredUser.id(),
                orderNo,
                request.version(),
                request.reason(),
                MDC.get("requestId")));
        return ApiResponse.success(result.order());
    }

    @GetMapping("/{orderNo}")
    public ApiResponse<OrderView> getMine(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable @Size(min = 1, max = 64) String orderNo) {
        return ApiResponse.success(orderQueryService.getMine(requireUser(user).id(), orderNo));
    }

    @GetMapping("/{orderNo}/history")
    public ApiResponse<OrderStatusHistoryPage> getMyHistory(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable @Size(min = 1, max = 64) String orderNo,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(orderStatusHistoryQueryService.getMine(
                requireUser(user).id(), orderNo, page, size));
    }

    @GetMapping
    public ApiResponse<OrderPage> searchMine(
            @AuthenticationPrincipal AuthenticatedUser user,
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
        AuthenticatedUser requiredUser = requireUser(user);
        return ApiResponse.success(orderQueryService.searchMine(requiredUser.id(), new OrderQuery(
                null,
                skuId,
                parseStatus(status),
                orderNo,
                keyword,
                createdFrom,
                createdTo,
                page,
                size)));
    }

    static OrderStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OrderStatus.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(OrderErrorCode.INVALID_QUERY);
        }
    }

    private static AuthenticatedUser requireUser(AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return user;
    }
}
