package com.apistation.openapi.internal.web;

import com.apistation.common.api.response.ApiResponse;
import com.apistation.product.api.SellableProductPage;
import com.apistation.product.api.SellableProductQuery;
import com.apistation.product.api.SellableProductReader;
import com.apistation.product.api.SellableProductView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/open-api/v1/products")
@Tag(name = "Products")
@ConditionalOnProperty(
        prefix = "apistation.openapi.signature",
        name = "enabled",
        havingValue = "true")
class OpenApiProductController {

    private static final String SELLABLE = "SELLABLE";

    private final SellableProductReader productReader;

    OpenApiProductController(SellableProductReader productReader) {
        this.productReader = productReader;
    }

    @GetMapping
    @Operation(
            operationId = "searchOpenApiProducts",
            summary = "查询可售商品",
            description = "按公开编码组合筛选本地可售 SKU；SELLABLE 不承诺供应商实时库存。")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "200", description = "稳定分页结果", useReturnTypeSchema = true)
    ApiResponse<ProductPageResponse> search(
            @Parameter(description = "国家/地区公开编码，服务端规范化为大写", example = "CN")
            @RequestParam(required = false) String countryCode,
            @Parameter(description = "服务项目公开编码，服务端规范化为大写", example = "EXAMPLE_SERVICE")
            @RequestParam(required = false) String serviceCode,
            @Parameter(description = "可选运营商公开编码，服务端规范化为大写", example = "EXAMPLE_OPERATOR")
            @RequestParam(required = false) String operatorCode,
            @Parameter(description = "三位币种编码，服务端规范化为大写", example = "CNY")
            @RequestParam(required = false) String currency,
            @Parameter(description = "从 0 开始的页号", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "每页 1–100 条", example = "20")
            @RequestParam(defaultValue = "20") int size) {
        SellableProductPage result = productReader.searchSellable(new SellableProductQuery(
                countryCode, serviceCode, operatorCode, currency, page, size));
        return ApiResponse.success(ProductPageResponse.from(result));
    }

    @GetMapping("/{skuCode}")
    @Operation(
            operationId = "getOpenApiProduct",
            summary = "查询商品详情",
            description = "不存在、下架、软删除或关联国家/服务不可用统一按商品不存在处理。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "公开商品详情", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "PRODUCT_SKU_NOT_FOUND",
                    content = @Content(schema = @Schema(ref = "#/components/schemas/OpenApiErrorResponse")))
    })
    ApiResponse<ProductResponse> get(
            @Parameter(description = "公开 SKU 编码", example = "EXAMPLE-SKU")
            @PathVariable String skuCode) {
        return ApiResponse.success(ProductResponse.from(
                productReader.getSellableByCode(skuCode)));
    }

    record ProductPageResponse(
            @Schema(description = "当前页商品", requiredMode = Schema.RequiredMode.REQUIRED)
            List<ProductResponse> items,
            @Schema(description = "当前页号", example = "0", minimum = "0")
            int page,
            @Schema(description = "每页大小", example = "20", minimum = "1", maximum = "100")
            int size,
            @Schema(description = "符合条件的总数", example = "1", minimum = "0")
            long totalElements,
            @Schema(description = "总页数", example = "1", minimum = "0")
            int totalPages) {

        ProductPageResponse {
            items = List.copyOf(items);
        }

        static ProductPageResponse from(SellableProductPage page) {
            return new ProductPageResponse(
                    page.items().stream().map(ProductResponse::from).toList(),
                    page.page(),
                    page.size(),
                    page.totalElements(),
                    page.totalPages());
        }
    }

    record ProductResponse(
            @Schema(description = "公开 SKU 编码", example = "EXAMPLE-SKU")
            String skuCode,
            @Schema(description = "国家/地区公开编码", example = "CN")
            String countryCode,
            @Schema(description = "国家/地区名称", example = "示例国家")
            String countryName,
            @Schema(description = "服务公开编码", example = "EXAMPLE_SERVICE")
            String serviceCode,
            @Schema(description = "服务名称", example = "示例服务")
            String serviceName,
            @Schema(description = "可空运营商公开编码", example = "EXAMPLE_OPERATOR", nullable = true)
            String operatorCode,
            @Schema(description = "固定四位小数价格字符串", example = "10.0000", pattern = "^\\d+\\.\\d{4}$")
            String salePrice,
            @Schema(description = "三位币种编码", example = "CNY")
            String currency,
            @Schema(description = "号码有效期秒数", example = "1200", minimum = "1")
            int validitySeconds,
            @Schema(description = "可空的用户单日购买上限", example = "5", nullable = true, minimum = "1")
            Integer dailyLimitPerUser,
            @Schema(description = "固定本地可售标记", example = "SELLABLE", allowableValues = "SELLABLE")
            String availability) {

        static ProductResponse from(SellableProductView product) {
            return new ProductResponse(
                    product.skuCode(),
                    product.countryCode(),
                    product.countryName(),
                    product.serviceCode(),
                    product.serviceName(),
                    product.operatorCode(),
                    product.salePrice().toPlainString(),
                    product.currency(),
                    product.validitySeconds(),
                    product.dailyLimitPerUser(),
                    SELLABLE);
        }
    }
}
