package com.apistation.openapi.internal.infrastructure;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.BooleanSchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

    static final String CUSTOMER_GROUP = "customer-v1";
    static final String ERROR_SCHEMA = "OpenApiErrorResponse";

    private static final String ERROR_SCHEMA_REF = "#/components/schemas/" + ERROR_SCHEMA;
    private static final String CLIENT_ID_SCHEME = "ApiClientId";
    private static final String TIMESTAMP_SCHEME = "ApiTimestamp";
    private static final String NONCE_SCHEME = "ApiNonce";
    private static final String SIGNATURE_VERSION_SCHEME = "ApiSignatureVersion";
    private static final String SIGNATURE_SCHEME = "ApiSignature";
    private static final Set<String> RESPONSES_WITHOUT_RATE_HEADERS = Set.of(
            "401", "413", "503");

    @Bean
    OpenAPI apiStationOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ApiStation API")
                        .description("ApiStation 短信服务中转站接口文档")
                        .version("v1"));
    }

    @Bean
    GroupedOpenApi customerOpenApi() {
        return GroupedOpenApi.builder()
                .group(CUSTOMER_GROUP)
                .displayName("ApiStation Customer Open API v1")
                .pathsToMatch("/open-api/v1/**")
                .addOpenApiCustomizer(OpenApiConfiguration::customizeCustomerOpenApi)
                .build();
    }

    private static void customizeCustomerOpenApi(OpenAPI openApi) {
        openApi.info(new Info()
                .title("ApiStation Customer Open API")
                .version("v1")
                .description("""
                        面向 API Client 的版本化客户接口。所有操作都要求五个 AS-HMAC-SHA256-V1 请求头；
                        Client Secret 只用于调用方离线计算签名，不是请求头，也不会进入本规范或 Swagger UI。
                        限流发生在认证与 nonce 保留之后，因此 HTTP 429 已消费本次 nonce，重试必须重新签名。
                        """));
        Components components = openApi.getComponents() == null
                ? new Components()
                : openApi.getComponents();
        addSecuritySchemes(components);
        components.addSchemas(ERROR_SCHEMA, errorResponseSchema());
        openApi.components(components);
        openApi.security(List.of(signatureRequirement()));
        openApi.tags(List.of(
                new Tag().name("Authentication").description("签名认证探针"),
                new Tag().name("Products").description("本地可售商品目录"),
                new Tag().name("Orders").description("本人订单创建、查询、短信和取消"),
                new Tag().name("Wallet").description("本人钱包余额只读查询")));
        if (openApi.getPaths() != null) {
            openApi.getPaths().values().forEach(pathItem ->
                    pathItem.readOperations().forEach(OpenApiConfiguration::customizeOperation));
        }
    }

    private static void addSecuritySchemes(Components components) {
        components
                .addSecuritySchemes(CLIENT_ID_SCHEME, headerScheme(
                        "X-Api-Client-Id", "网站创建 API Client 时获得的公开 Client ID"))
                .addSecuritySchemes(TIMESTAMP_SCHEME, headerScheme(
                        "X-Api-Timestamp", "签名时刻的 Unix epoch 秒，默认允许服务器时间前后 5 分钟"))
                .addSecuritySchemes(NONCE_SCHEME, headerScheme(
                        "X-Api-Nonce", "每次请求唯一的 16–128 位随机值；429 重试也必须更换"))
                .addSecuritySchemes(SIGNATURE_VERSION_SCHEME, headerScheme(
                        "X-Api-Signature-Version", "固定值 AS-HMAC-SHA256-V1"))
                .addSecuritySchemes(SIGNATURE_SCHEME, headerScheme(
                        "X-Api-Signature", "规范请求的 HMAC-SHA256，使用 Client Secret 计算并编码为 64 位小写十六进制"));
    }

    private static SecurityScheme headerScheme(String name, String description) {
        return new SecurityScheme()
                .type(SecurityScheme.Type.APIKEY)
                .in(SecurityScheme.In.HEADER)
                .name(name)
                .description(description);
    }

    private static SecurityRequirement signatureRequirement() {
        return new SecurityRequirement()
                .addList(CLIENT_ID_SCHEME)
                .addList(TIMESTAMP_SCHEME)
                .addList(NONCE_SCHEME)
                .addList(SIGNATURE_VERSION_SCHEME)
                .addList(SIGNATURE_SCHEME);
    }

    private static void customizeOperation(io.swagger.v3.oas.models.Operation operation) {
        ApiResponses responses = operation.getResponses() == null
                ? new ApiResponses()
                : operation.getResponses();
        responses.putIfAbsent("400", errorResponse("请求格式、查询参数或字段校验失败"));
        responses.putIfAbsent("401", errorResponse("签名、客户端状态、来源 IP、时间戳或 nonce 校验失败"));
        responses.putIfAbsent("405", errorResponse("请求方法不受支持"));
        responses.putIfAbsent("413", errorResponse("请求正文超过签名过滤器允许的大小"));
        responses.putIfAbsent("415", errorResponse("请求内容类型不受支持"));
        responses.putIfAbsent("429", rateLimitedResponse());
        responses.putIfAbsent("500", errorResponse("未预期的服务端错误；响应不包含内部异常"));
        responses.putIfAbsent("503", errorResponse("认证、限流、短信保护或其他必要依赖暂时不可用"));
        responses.forEach((status, response) -> {
            normalizeJsonContent(response);
            if (!RESPONSES_WITHOUT_RATE_HEADERS.contains(status)) {
                addRateHeaders(response);
            }
        });
        operation.responses(responses);
    }

    private static ApiResponse rateLimitedResponse() {
        ApiResponse response = errorResponse("客户端固定窗口额度已用尽；本次 nonce 已消费");
        addRateHeaders(response);
        response.addHeaderObject("Retry-After", secondsHeader("使用新 nonce 重试前至少等待的秒数"));
        return response;
    }

    private static void addRateHeaders(ApiResponse response) {
        if (response.getHeaders() == null || !response.getHeaders().containsKey("X-RateLimit-Limit")) {
            response.addHeaderObject("X-RateLimit-Limit", countHeader("当前 API Client 的每分钟上限", 1));
        }
        if (!response.getHeaders().containsKey("X-RateLimit-Remaining")) {
            response.addHeaderObject("X-RateLimit-Remaining", countHeader("当前窗口剩余请求次数", 0));
        }
        if (!response.getHeaders().containsKey("X-RateLimit-Reset")) {
            response.addHeaderObject("X-RateLimit-Reset", secondsHeader("当前窗口重置前的剩余秒数"));
        }
    }

    private static Header countHeader(String description, int minimum) {
        return new Header()
                .description(description)
                .schema(new IntegerSchema().format("int32").minimum(BigDecimal.valueOf(minimum)));
    }

    private static Header secondsHeader(String description) {
        return new Header()
                .description(description)
                .schema(new IntegerSchema().format("int64").minimum(BigDecimal.ONE));
    }

    private static ApiResponse errorResponse(String description) {
        return new ApiResponse()
                .description(description)
                .content(new Content()
                        .addMediaType(org.springframework.http.MediaType.APPLICATION_JSON_VALUE,
                                new MediaType().schema(new ObjectSchema().$ref(ERROR_SCHEMA_REF))));
    }

    private static void normalizeJsonContent(ApiResponse response) {
        Content content = response.getContent();
        if (content == null || !content.containsKey(org.springframework.http.MediaType.ALL_VALUE)) {
            return;
        }
        MediaType schema = content.remove(org.springframework.http.MediaType.ALL_VALUE);
        content.putIfAbsent(org.springframework.http.MediaType.APPLICATION_JSON_VALUE, schema);
    }

    private static ObjectSchema errorResponseSchema() {
        ObjectSchema errorDetail = (ObjectSchema) new ObjectSchema()
                .required(List.of("field", "message"))
                .addProperty("field", new StringSchema().example("skuCode"))
                .addProperty("message", new StringSchema().example("不能为空"));
        return (ObjectSchema) new ObjectSchema()
                .required(List.of("success", "code", "message", "data", "errors", "timestamp"))
                .addProperty("success", new BooleanSchema().example(false))
                .addProperty("code", new StringSchema().example("OPENAPI_AUTHENTICATION_FAILED"))
                .addProperty("message", new StringSchema().example("开放 API 身份认证失败"))
                .addProperty("data", new ObjectSchema().types(Set.of("object", "null")).example(null))
                .addProperty("errors", new ArraySchema().items(errorDetail))
                .addProperty("timestamp", new StringSchema().format("date-time"));
    }
}
