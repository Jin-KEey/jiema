package com.apistation.openapi.internal.web;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.application.ApiClientPrincipal;
import com.apistation.message.api.CustomerSmsMessagePage;
import com.apistation.message.api.CustomerSmsMessageQuery;
import com.apistation.message.api.CustomerSmsMessageReader;
import com.apistation.message.api.MessageErrorCode;
import com.apistation.order.api.CustomerOrderCreateCommand;
import com.apistation.order.api.CustomerOrderCreateResult;
import com.apistation.order.api.CustomerOrderCreator;
import com.apistation.order.api.CustomerOrderCancelCommand;
import com.apistation.order.api.CustomerOrderCancelResult;
import com.apistation.order.api.CustomerOrderCanceller;
import com.apistation.order.api.CustomerOrderDetailView;
import com.apistation.order.api.CustomerOrderReader;
import com.apistation.order.api.CustomerOrderView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.ObjectProvider;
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

@RestController
@Validated
@RequestMapping("/open-api/v1/orders")
@Tag(name = "Orders")
@ConditionalOnProperty(
        prefix = "apistation.openapi.signature",
        name = "enabled",
        havingValue = "true")
class OpenApiOrderController {

    private final CustomerOrderCreator orderCreator;
    private final CustomerOrderCanceller orderCanceller;
    private final CustomerOrderReader orderReader;
    private final ObjectProvider<CustomerSmsMessageReader> messageReaderProvider;

    OpenApiOrderController(
            CustomerOrderCreator orderCreator,
            CustomerOrderCanceller orderCanceller,
            CustomerOrderReader orderReader,
            ObjectProvider<CustomerSmsMessageReader> messageReaderProvider) {
        this.orderCreator = orderCreator;
        this.orderCanceller = orderCanceller;
        this.orderReader = orderReader;
        this.messageReaderProvider = messageReaderProvider;
    }

    @PostMapping("/{orderNo}/cancel")
    @Operation(
            operationId = "cancelOpenApiOrder",
            summary = "取消本人订单",
            description = "服务端锁定当前版本后执行资源幂等取消；首次取消精确解冻一次，重放不会覆盖原因或重复解冻。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "取消结果或已取消重放", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "ORDER_NOT_FOUND；他人订单同样按不存在处理",
                    content = @Content(schema = @Schema(ref = "#/components/schemas/OpenApiErrorResponse"))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "ORDER_NOT_CANCELLABLE 或 ORDER_STATE_CONFLICT",
                    content = @Content(schema = @Schema(ref = "#/components/schemas/OpenApiErrorResponse")))
    })
    ApiResponse<OrderCancellationResponse> cancel(
            @AuthenticationPrincipal ApiClientPrincipal principal,
            @Parameter(description = "本人订单号", example = "SO-EXAMPLE-001")
            @PathVariable @Size(min = 1, max = 64) String orderNo,
            @Valid @RequestBody OpenApiOrderCancelRequest request) {
        ApiClientPrincipal requiredPrincipal = requirePrincipal(principal);
        CustomerOrderCancelResult result = orderCanceller.cancel(new CustomerOrderCancelCommand(
                requiredPrincipal.userId(), orderNo, request.reason(), MDC.get("requestId")));
        return ApiResponse.success(OrderCancellationResponse.from(result));
    }

    @PostMapping
    @Operation(
            operationId = "createOpenApiOrder",
            summary = "创建订单并冻结资金",
            description = "业务 idempotencyKey 在用户范围内幂等，与每次请求都必须变化的签名 nonce 分离；本接口只创建到 CREATED，不申请号码。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "201", description = "首次创建订单", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "相同用户、幂等键和 SKU 的稳定重放", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "商品/钱包不可用、余额不足、日限额、幂等冲突或状态竞争",
                    content = @Content(schema = @Schema(ref = "#/components/schemas/OpenApiErrorResponse")))
    })
    ResponseEntity<ApiResponse<OrderResponse>> create(
            @AuthenticationPrincipal ApiClientPrincipal principal,
            @Valid @RequestBody OpenApiOrderCreateRequest request,
            HttpServletRequest httpRequest) {
        ApiClientPrincipal requiredPrincipal = requirePrincipal(principal);
        CustomerOrderCreateResult result = orderCreator.create(new CustomerOrderCreateCommand(
                requiredPrincipal.userId(),
                request.skuCode(),
                request.idempotencyKey(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId"),
                request.receptionKeyword()));
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status)
                .body(ApiResponse.success(OrderResponse.from(result.order())));
    }

    @GetMapping("/{orderNo}")
    @Operation(
            operationId = "getOpenApiOrder",
            summary = "查询本人订单详情",
            description = "只返回公开业务快照和时间点，不返回数据库 ID、版本、号码、密文或供应商字段。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "订单详情", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "ORDER_NOT_FOUND；他人订单同样按不存在处理",
                    content = @Content(schema = @Schema(ref = "#/components/schemas/OpenApiErrorResponse")))
    })
    ApiResponse<OrderDetailResponse> get(
            @AuthenticationPrincipal ApiClientPrincipal principal,
            @Parameter(description = "本人订单号", example = "SO-EXAMPLE-001")
            @PathVariable @Size(min = 1, max = 64) String orderNo) {
        ApiClientPrincipal requiredPrincipal = requirePrincipal(principal);
        return ApiResponse.success(OrderDetailResponse.from(
                orderReader.getOwned(requiredPrincipal.userId(), orderNo)));
    }

    @GetMapping("/{orderNo}/messages")
    @Operation(
            operationId = "getOpenApiOrderMessages",
            summary = "分页查询本人订单短信",
            description = "按 receivedAt、内部稳定序号升序分页；只返回受控解密后的正文、可空验证码和接收时间。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "短信分页；等待中且尚无短信时返回空页", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "ORDER_NOT_FOUND；他人订单同样按不存在处理",
                    content = @Content(schema = @Schema(ref = "#/components/schemas/OpenApiErrorResponse")))
    })
    ApiResponse<CustomerSmsMessagePage> messages(
            @AuthenticationPrincipal ApiClientPrincipal principal,
            @Parameter(description = "本人订单号", example = "SO-EXAMPLE-001")
            @PathVariable @Size(min = 1, max = 64) String orderNo,
            @Parameter(description = "从 0 开始的页号", example = "0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "每页 1–100 条", example = "20")
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        ApiClientPrincipal requiredPrincipal = requirePrincipal(principal);
        orderReader.getOwned(requiredPrincipal.userId(), orderNo);
        CustomerSmsMessageReader messageReader = messageReaderProvider.getIfAvailable();
        if (messageReader == null) {
            throw new BusinessException(MessageErrorCode.PROTECTION_UNAVAILABLE);
        }
        return ApiResponse.success(messageReader.getOwned(new CustomerSmsMessageQuery(
                requiredPrincipal.userId(), orderNo, page, size)));
    }

    private static ApiClientPrincipal requirePrincipal(ApiClientPrincipal principal) {
        if (principal == null) {
            throw new BusinessException(OpenApiErrorCode.API_AUTHENTICATION_FAILED);
        }
        return principal;
    }

    record OrderResponse(
            @Schema(description = "订单号", example = "SO-EXAMPLE-001")
            String orderNo,
            @Schema(description = "公开 SKU 编码", example = "EXAMPLE-SKU")
            String skuCode,
            @Schema(description = "国家/地区公开编码", example = "CN")
            String countryCode,
            @Schema(description = "服务公开编码", example = "EXAMPLE_SERVICE")
            String serviceCode,
            @Schema(description = "服务名称", example = "示例服务")
            String serviceName,
            @Schema(description = "固定四位小数价格字符串", example = "10.0000", pattern = "^\\d+\\.\\d{4}$")
            String salePrice,
            @Schema(description = "三位币种编码", example = "CNY")
            String currency,
            @Schema(description = "订单状态", example = "CREATED")
            String status,
            @Schema(description = "订单到期时间，服务器时区为 Asia/Shanghai")
            LocalDateTime expiresAt,
            @Schema(description = "创建时间，服务器时区为 Asia/Shanghai")
            LocalDateTime createdAt) {

        static OrderResponse from(CustomerOrderView order) {
            return new OrderResponse(
                    order.orderNo(),
                    order.skuCode(),
                    order.countryCode(),
                    order.serviceCode(),
                    order.serviceName(),
                    order.salePrice().toPlainString(),
                    order.currency(),
                    order.status().name(),
                    order.expiresAt(),
                    order.createdAt());
        }
    }

    record OrderDetailResponse(
            @Schema(description = "订单号", example = "SO-EXAMPLE-001")
            String orderNo,
            @Schema(description = "公开 SKU 编码", example = "EXAMPLE-SKU")
            String skuCode,
            @Schema(description = "国家/地区公开编码", example = "CN")
            String countryCode,
            @Schema(description = "服务公开编码", example = "EXAMPLE_SERVICE")
            String serviceCode,
            @Schema(description = "服务名称", example = "示例服务")
            String serviceName,
            @Schema(description = "固定四位小数价格字符串", example = "10.0000", pattern = "^\\d+\\.\\d{4}$")
            String salePrice,
            @Schema(description = "三位币种编码", example = "CNY")
            String currency,
            @Schema(description = "订单状态", example = "WAITING_MESSAGE")
            String status,
            @Schema(description = "号码分配时间", nullable = true)
            LocalDateTime allocatedAt,
            @Schema(description = "首次短信接收时间", nullable = true)
            LocalDateTime messageReceivedAt,
            @Schema(description = "订单完成时间", nullable = true)
            LocalDateTime completedAt,
            @Schema(description = "订单取消时间", nullable = true)
            LocalDateTime cancelledAt,
            @Schema(description = "订单到期时间")
            LocalDateTime expiresAt,
            @Schema(description = "创建时间")
            LocalDateTime createdAt,
            @Schema(description = "最后更新时间")
            LocalDateTime updatedAt) {

        static OrderDetailResponse from(CustomerOrderDetailView order) {
            return new OrderDetailResponse(
                    order.orderNo(),
                    order.skuCode(),
                    order.countryCode(),
                    order.serviceCode(),
                    order.serviceName(),
                    order.salePrice().toPlainString(),
                    order.currency(),
                    order.status().name(),
                    order.allocatedAt(),
                    order.messageReceivedAt(),
                    order.completedAt(),
                    order.cancelledAt(),
                    order.expiresAt(),
                    order.createdAt(),
                    order.updatedAt());
        }
    }

    record OrderCancellationResponse(
            @Schema(description = "订单号", example = "SO-EXAMPLE-001")
            String orderNo,
            @Schema(description = "固定为 CANCELLED", example = "CANCELLED", allowableValues = "CANCELLED")
            String status,
            @Schema(description = "首次取消时间")
            LocalDateTime cancelledAt,
            @Schema(description = "true 表示返回既有取消结果且没有再次解冻", example = "false")
            boolean replayed) {

        static OrderCancellationResponse from(CustomerOrderCancelResult result) {
            return new OrderCancellationResponse(
                    result.orderNo(),
                    result.status().name(),
                    result.cancelledAt(),
                    !result.cancelledNow());
        }
    }
}
