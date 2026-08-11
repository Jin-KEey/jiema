# ApiStation Customer Open API v1 调用示例

客户专用规范只包含 `/open-api/v1/**`：

- OpenAPI JSON：`/v3/api-docs/customer-v1`
- Swagger UI：打开 `/swagger-ui.html` 后选择 `ApiStation Customer Open API v1`

生产环境只有在 `OPENAPI_ENABLED=true` 时才暴露上述文档。这个开关不启用业务 API，也不会放宽签名、来源 IP、nonce 或限流规则。

## 安全边界

Swagger UI 只描述五个签名请求头，不接收、不保存也不会自动使用 Client Secret。Secret 只能在调用方进程内用于离线 HMAC 计算，不能放入 URL、请求头、源码、日志或命令参数。

调用必须携带：

```text
X-Api-Client-Id
X-Api-Timestamp
X-Api-Nonce
X-Api-Signature-Version: AS-HMAC-SHA256-V1
X-Api-Signature
```

签名原文是八行 UTF-8 文本：

```text
AS-HMAC-SHA256-V1
{UPPERCASE_HTTP_METHOD}
{RAW_ENCODED_PATH}
{CANONICAL_QUERY}
{LOWERCASE_SHA256_BODY_HEX}
{EPOCH_SECONDS}
{NONCE}
{CLIENT_ID}
```

查询参数按 UTF-8 百分号解码，再以 RFC 3986 非保留字符规则和大写百分号重新编码，最后按编码后的名称和值排序。重复键保留；没有 `=` 的参数按空值处理；`+` 是字面加号，不是空格。正文摘要必须使用实际发送的原始字节。

## 订单与短信可见窗口

`GET /open-api/v1/orders/{orderNo}` 和 `GET /open-api/v1/orders/{orderNo}/messages` 只返回当前 Client 所属用户、创建后严格未满 20 分钟且订单自然有效期未到的订单。到达任一截止点时按不存在处理；消息接口会先检查订单可见性，再读取和解密短信，因此过期请求不会返回号码、短信或验证码。这个规则只限制客户投影，不删除订单、资金、消息、供应商或审计事实；ADMIN 内部查询不使用该窗口。

## Java 21 单文件示例

[ApiStationOpenApiExample.java](./ApiStationOpenApiExample.java) 只使用 JDK 21，覆盖一个无正文 GET 和一个 JSON POST，并在内存中生成时间戳、随机 nonce、正文摘要和 HMAC。Client ID 与 Secret 只从当前 PowerShell 进程环境读取：

```powershell
$env:APISTATION_EXAMPLE_BASE_URL = 'http://localhost:8080'
$env:APISTATION_EXAMPLE_CLIENT_ID = '<网站创建的 Client ID>'
$env:APISTATION_EXAMPLE_CLIENT_SECRET = '<本次创建或重置时展示的 Client Secret>'

java .\docs\openapi\ApiStationOpenApiExample.java ping
java .\docs\openapi\ApiStationOpenApiExample.java create-order 'EXAMPLE-SKU' 'order-example-001'

Remove-Item Env:APISTATION_EXAMPLE_CLIENT_SECRET
Remove-Item Env:APISTATION_EXAMPLE_CLIENT_ID
Remove-Item Env:APISTATION_EXAMPLE_BASE_URL
```

`idempotencyKey` 是用户范围的订单业务幂等键，可以用于安全重试相同下单业务；`X-Api-Nonce` 是单次认证随机值，每次请求都必须更换。HTTP 429 已消费 nonce，等待 `Retry-After` 后也必须生成新 nonce 和签名。

示例只打印 HTTP 状态和服务端响应，不打印 Client Secret、规范串或签名。示例中的编码和签名算法由项目自动化测试与服务端 `OpenApiRequestCanonicalizer` 交叉验证。

修改客户接口、签名、限流或公开 schema 后，按[客户开放 API 回归矩阵](./REGRESSION_MATRIX.md)选择常规和真实依赖门禁。
