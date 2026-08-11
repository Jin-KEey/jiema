# ApiStation

ApiStation 是基于 Java 21 和 Spring Boot 构建的短信服务中转站后端工程。

网站端工程位于 [ApiStationWeb](../ApiStationWeb/README.md)，页面范围、接口契约、安全边界和分阶段实施要求见 [前端开发文档](../docs/planning/前端开发文档.md)。客户服务器接入 `/open-api/v1/**` 时仍以 [OpenAPI 文档](docs/openapi/README.md) 为准，不能在浏览器中保存 Client Secret 或实现 HMAC 调用。

## IDE 导入

1. 使用 IntelliJ IDEA 打开本目录，或直接导入 `pom.xml`。
2. Project SDK 和 Maven Runner JRE 均选择 JDK 21。
3. Maven 使用项目自带的 Wrapper。
4. 文件编码设置为 UTF-8。
5. 项目使用 Lombok 时，需要在 IDE 中启用 Annotation Processing。

本机已发现的 JDK 21 路径：

```text
D:\java1\JDK\JAVA21
```

## 技术基础

- Java 21
- Spring Boot 4.1.0
- Spring MVC
- Spring Security
- Jakarta Validation
- Spring Data JPA
- MySQL
- Redis
- Flyway
- Spring Boot Actuator
- springdoc-openapi
- JUnit 5、H2 和 Testcontainers
- ArchUnit 模块边界测试

## 模块化结构

项目业务模块采用 `api + internal` 边界，并在内部区分 application、domain、infrastructure 和 web。详细规则请查看 `ARCHITECTURE.md`。

## 统一响应与异常

Controller 的成功响应使用 `ApiResponse.success(data)`，业务模块使用实现了 `ErrorCode` 的稳定错误码并在无法继续当前用例时抛出 `BusinessException`。`GlobalExceptionHandler` 统一处理参数校验、请求格式、业务异常、404/405/415 和未知异常。

固定响应结构：

```json
{
  "success": true,
  "code": "COMMON_SUCCESS",
  "message": "成功",
  "data": {},
  "errors": [],
  "timestamp": "2026-07-30T06:00:00Z"
}
```

校验失败时 `errors` 返回字段名和安全提示；未知异常只返回 `COMMON_INTERNAL_ERROR` 与通用消息，异常详情和堆栈不会进入 HTTP 响应。业务错误应使用业务模块自己的 `ErrorCode`，不要临时返回随意字符串或直接暴露异常消息。

## 用户注册与登录

匿名用户可以调用：

```http
POST /api/auth/register
Content-Type: application/json

{
  "username": "New_User",
  "password": "StrongPass123!",
  "nickname": "新用户"
}
```

注册规则：

- 用户名为 4–32 位，必须以字母开头，只能包含字母、数字和下划线；保存前去除首尾空白并转为小写。
- 密码为 8–72 位可见 ASCII 字符，必须同时包含大写字母、小写字母、数字和特殊字符。
- 密码使用 Spring Security 委托式 `{bcrypt}` 哈希保存，响应和日志均不返回原始密码或哈希。
- 用户名由应用预检查，`uk_sys_user_username` 唯一约束负责并发场景的最终防重。
- 注册成功的用户为 `NORMAL`、`ACTIVE`，并在同一事务中绑定有效的 `USER` 角色。

成功返回 HTTP 201 和用户 ID、规范化用户名、昵称、状态及创建时间。重复用户名返回 HTTP 409 与 `AUTH_USERNAME_ALREADY_EXISTS`；参数错误返回 HTTP 400 与字段级错误。注册与登录两个精确 POST 路径允许匿名访问并忽略 CSRF，其他请求默认需要登录。

网站端登录使用服务端 `JSESSIONID` 会话，不与 `/open-api/v1/**` 已实现的 API 客户端签名认证混用：

```http
POST /api/auth/login
Content-Type: application/json

{
  "username": "new_user",
  "password": "StrongPass123!"
}
```

- `POST /api/auth/login`：匿名登录，成功后轮换会话 ID，返回当前用户和角色。
- `GET /api/auth/me`：使用现有会话查询当前用户。
- `GET /api/auth/csrf`：获取当前会话的 CSRF 请求头名称和 Token。
- `POST /api/auth/logout`：必须登录，并携带从 `/api/auth/csrf` 获取的 CSRF Token；成功后清除认证上下文并使会话失效。
- `PUT /api/auth/password`：必须登录并携带 CSRF Token，验证当前密码后修改密码；成功后立即注销当前会话。

未知用户名与错误密码统一返回 HTTP 401、`AUTH_LOGIN_FAILED` 和相同提示，避免泄露账号是否存在。禁用或处于锁定期的账号返回 HTTP 403 与 `AUTH_ACCOUNT_UNAVAILABLE`；同一账号连续失败 5 次会锁定 15 分钟，过期后自动解除，成功登录会清零失败次数并更新最后登录信息。登录成功和失败都会写入受控审计字段，不记录密码、认证头或密码哈希。

会话默认 30 分钟超时，Cookie 使用 `HttpOnly` 和 `SameSite=Lax`；生产 Profile 默认启用 `Secure`。

## 密码与用户状态

修改密码请求示例：

```http
PUT /api/auth/password
Content-Type: application/json
X-CSRF-TOKEN: <当前会话 Token>

{
  "currentPassword": "StrongPass123!",
  "newPassword": "NewStrongPass456!"
}
```

新密码复用注册时的 8–72 位强度规则，不能与当前密码相同。当前密码错误返回 `AUTH_CURRENT_PASSWORD_INCORRECT`；重复使用当前密码返回 `AUTH_PASSWORD_REUSE_NOT_ALLOWED`。修改成功后旧密码失效，当前会话被注销，客户端必须使用新密码重新登录。

管理员状态变更接口为 `PATCH /admin-api/users/{userId}/status`，请求包含目标 `status` 和必填 `reason`。当前只允许管理员把其他用户变更为 `ACTIVE` 或 `DISABLED`：`LOCKED` 只由登录失败策略管理，不能人工设置；重复状态和管理员修改自身状态会被拒绝。用户被禁用后无法重新登录，其已有会话会在下一次请求时失效。系统会在每次已认证请求前重新确认用户状态和有效角色，防止禁用或角色撤销后旧会话继续沿用旧权限。成功变更与成功审计在同一事务中提交；自身状态、用户不存在、重复状态和乐观锁冲突等业务拒绝会尽力写入独立失败审计，审计不可用时不会覆盖原业务错误。

## 管理员操作审计

`GET /admin-api/audit/operations` 仅允许 `ADMIN` 查询操作审计，支持以下可选参数：

- `operatorId`：操作者用户 ID。
- `operation`：稳定操作码，用户状态变更为 `USER_STATUS_CHANGE`。
- `result`：`SUCCESS` 或 `FAILED`。
- `targetType`、`targetId`：目标类型和业务标识。
- `from`、`to`：ISO-8601 本地日期时间范围。
- `page`、`size`：从 0 开始的页码，页大小为 1–100，默认 20。

接口按创建时间和主键倒序稳定分页。当前审计详情只返回状态前后值、请求状态、国家/服务/SKU 编码、受控关联 ID、价格币种、名称、变更字段、脱敏原因和稳定错误码等白名单字段；密码、认证头、会话 ID、完整请求体和异常堆栈不会写入或返回。

## 国家/地区管理

网站登录用户可以调用 `GET /api/countries`，只返回 `ACTIVE` 且未删除的国家/地区，按 `sortNo`、`id` 升序排列。

管理端接口统一位于 `/admin-api/countries`，仅允许 `ADMIN`：

- `POST /admin-api/countries`：创建；写操作要求有效 CSRF Token，编码会去除首尾空白并转为大写。
- `GET /admin-api/countries/{countryId}`：查询详情。
- `GET /admin-api/countries`：分页查询，支持 `keyword`、`status`、`page`、`size`，页大小为 1–100。
- `PUT /admin-api/countries/{countryId}`：修改基础资料，请求必须携带当前 `version` 和 `reason`。
- `PATCH /admin-api/countries/{countryId}/status`：在 `ACTIVE`、`INACTIVE` 间变更状态，必须携带 `version` 和 `reason`。
- `DELETE /admin-api/countries/{countryId}`：逻辑删除，查询参数必须包含 `version` 和 `reason`。

国家编码由应用预检查和数据库唯一约束共同保护，并发重复映射为稳定 409。已逻辑删除的编码仍保留，不能重复创建；被 `product_sku` 引用的国家不能删除。更新、状态变更和删除使用 V2 已有 `version` 乐观锁。创建、修改、状态变更和删除分别使用 `COUNTRY_CREATE`、`COUNTRY_UPDATE`、`COUNTRY_STATUS_CHANGE`、`COUNTRY_DELETE` 写入受控管理员审计；成功业务和成功审计同事务提交，业务拒绝尽力写失败审计。

## 服务项目管理

网站登录用户可以调用 `GET /api/services`，只返回 `ACTIVE` 且未删除的服务项目，按 `sortNo`、`id` 升序排列。

管理端接口统一位于 `/admin-api/services`，仅允许 `ADMIN`：

- `POST /admin-api/services`：创建；写操作要求有效 CSRF Token，编码会去除首尾空白并转为大写。
- `GET /admin-api/services/{serviceId}`：查询详情。
- `GET /admin-api/services`：分页查询，支持 `keyword`、`status`、`page`、`size`，页大小为 1–100。
- `PUT /admin-api/services/{serviceId}`：修改基础资料，请求必须携带当前 `version` 和 `reason`。
- `PATCH /admin-api/services/{serviceId}/status`：在 `ACTIVE`、`INACTIVE` 间变更状态，必须携带 `version` 和 `reason`。
- `DELETE /admin-api/services/{serviceId}`：逻辑删除，查询参数必须包含 `version` 和 `reason`。

服务编码允许字母、数字、下划线和连字符，由应用预检查和数据库唯一约束共同保护，并发重复映射为稳定 409。已逻辑删除的编码仍保留；被任意历史 `product_sku` 引用的服务不能删除。更新、状态变更和删除使用 V2 已有 `version` 乐观锁。创建、修改、状态变更和删除分别使用 `SERVICE_CREATE`、`SERVICE_UPDATE`、`SERVICE_STATUS_CHANGE`、`SERVICE_DELETE` 写入受控管理员审计；成功业务和成功审计同事务提交，业务拒绝尽力写失败审计。本功能直接复用 V2 `product_service`，未新增或修改 Flyway 迁移。

## 商品 SKU 和价格管理

网站登录用户可以调用 `GET /api/products` 分页查询可售商品，支持可选 `countryId`、`serviceId`、`page`、`size`。只有 SKU、国家和服务均为 `ACTIVE` 且未删除的数据才会返回，按 `sortNo`、`id` 升序稳定排序。

管理端接口统一位于 `/admin-api/skus`，仅允许 `ADMIN`：

- `POST /admin-api/skus`：创建；SKU、运营商和币种编码统一大写，运营商默认 `ANY`、币种默认 `CNY`、有效期默认 1200 秒、状态默认 `DRAFT`。
- `GET /admin-api/skus/{skuId}`：查询详情。
- `GET /admin-api/skus`：分页查询，支持 `keyword`、`status`、`countryId`、`serviceId`、`page`、`size`，页大小为 1–100。
- `PUT /admin-api/skus/{skuId}`：修改关联、价格、有效期、限购和排序，必须携带当前 `version` 和 `reason`。
- `PATCH /admin-api/skus/{skuId}/status`：在 `DRAFT`、`ACTIVE`、`INACTIVE` 间变更状态，必须携带当前 `version` 和 `reason`；发布时重新检查关联国家和服务。
- `DELETE /admin-api/skus/{skuId}`：逻辑删除，查询参数必须包含 `version` 和 `reason`。

价格使用 `BigDecimal` 精确映射 MySQL `DECIMAL(19,4)`，最多 15 位整数和 4 位小数，禁止负数。SKU 编码以及“国家 + 服务 + 运营商 + 币种”两个唯一维度由应用预检查和数据库约束共同保护；逻辑删除后仍保留，被任意历史 `sms_order` 引用的 SKU 不能删除。创建、修改、状态和删除分别使用 `SKU_CREATE`、`SKU_UPDATE`、`SKU_STATUS_CHANGE`、`SKU_DELETE` 写入受控审计。本功能复用 V2 `product_sku`，未新增或修改 Flyway 迁移。

## 钱包账户

登录用户的钱包接口如下：

- `POST /api/wallet/accounts`：按币种显式开户，要求有效 CSRF；首次创建返回 HTTP 201，账户已存在时幂等返回 HTTP 200。
- `GET /api/wallet/accounts`：查询当前登录用户的全部账户。
- `GET /api/wallet/accounts/{currency}`：按币种查询当前登录用户自己的账户。

管理端提供 `GET /admin-api/wallet/accounts` 分页查询、`GET /admin-api/wallet/accounts/{accountId}` 详情，以及 `PATCH /admin-api/wallet/accounts/{accountId}/status` 状态变更。状态变更只允许 `ACTIVE` 与 `FROZEN`，要求 ADMIN、有效 CSRF、当前 `version` 和原因。

账户以 `user_id + currency` 唯一，币种统一大写。可用余额与冻结余额使用 `BigDecimal` 精确映射 `DECIMAL(19,4)`，开户时均为 `0.0000`；本阶段没有提供任何直接修改余额的 HTTP 接口。开户和状态变更分别写入 `WALLET_ACCOUNT_CREATE`、`WALLET_ACCOUNT_STATUS_CHANGE` 受控审计。本功能复用 V4 `wallet_account`，未新增或修改 Flyway 迁移。

## 资金流水

资金变化只允许通过 wallet 模块公开的 `WalletLedger` 契约执行，当前支持：

- `RECHARGE`：增加可用余额，方向为 `IN`。
- `FREEZE`：可用余额转为冻结余额，方向为 `FREEZE`。
- `DEBIT`：从冻结余额扣除，方向为 `OUT`，必须引用原冻结流水。
- `UNFREEZE`：冻结余额退回可用余额，方向为 `UNFREEZE`，必须引用原冻结流水。
- `REFUND`：增加可用余额，方向为 `IN`，必须引用原扣款流水。

`ADJUST` 尚未开放。每次记账使用用户级数据库行锁串行化，`user_id + idempotency_key` 保证幂等；相同请求返回原流水，不同参数复用幂等键时返回冲突。余额更新、账户版本递增和流水追加在同一事务内完成，扣款/解冻/退款的累计金额不得超过被引用流水。应用层只提供追加仓储，不提供流水更新或删除能力。

登录用户可调用 `GET /api/wallet/transactions` 分页查询本人流水，或调用 `GET /api/wallet/transactions/{transactionNo}` 查询本人详情。管理端对应接口为 `GET /admin-api/wallet/transactions` 和 `GET /admin-api/wallet/transactions/{transactionNo}`；分页可按用户、账户、币种、类型、方向和业务号筛选。当前没有资金写入 HTTP 接口。本功能复用 V4 `wallet_transaction`，未新增或修改 Flyway 迁移。

## 模拟充值

第一版仅提供 `TEST` 模拟渠道。登录用户通过 `POST /api/wallet/recharges` 为本人已存在且为 `ACTIVE` 的币种账户创建充值单，请求体包含 `currency`、大于 0 且最多四位小数的 `amount`，以及最长 128 字符的 `idempotencyKey`；写请求要求有效 CSRF。首次成功返回 HTTP 201，相同用户使用同一幂等键和相同金额/币种重试时返回原充值单及 HTTP 200，不同参数复用幂等键时返回稳定冲突。

充值单使用 `PENDING`、`PAID`、`CLOSED`、`FAILED` 显式状态机；当前 TEST 成功流程在同一事务内完成 `PENDING → PAID`、钱包余额增加和 `RECHARGE` 流水追加，资金流水以充值单号作为 `bizNo`。任一写入失败时充值单、余额和流水整体回滚。用户可调用 `GET /api/wallet/recharges` 和 `GET /api/wallet/recharges/{rechargeNo}` 查询本人数据；管理端对应接口为 `GET /admin-api/wallet/recharges` 和 `GET /admin-api/wallet/recharges/{rechargeNo}`，分页支持用户、账户、币种、渠道和状态筛选。实现复用 V4 `wallet_recharge_order` 及 P2-005 `WalletLedger`，未新增或修改 Flyway 迁移。

## 订单创建

登录用户通过 `POST /api/orders` 创建本人订单，请求体只包含正整数 `skuId` 和最长 128 字符的 `idempotencyKey`，并要求有效 CSRF。首次创建返回 HTTP 201；同一用户使用相同幂等键和相同 SKU 重试时返回原订单及 HTTP 200，不同 SKU 复用幂等键时返回 `ORDER_IDEMPOTENCY_CONFLICT`。

创建事务先锁定当前用户行，再读取 product 模块提供的可售商品快照，要求 SKU、国家和服务均为 `ACTIVE` 且未删除；按 `Asia/Shanghai` 自然日统计同一用户同一 SKU 的已创建订单执行日限购；随后读取同币种活动钱包，要求可用余额不低于商品售价。成功后把国家编码、服务编码、服务名称、售价和币种固化到 V5 `sms_order`，状态为 `CREATED`，过期时间为创建时间加 SKU 有效秒数，并在同一事务追加 `from_status = null`、`to_status = CREATED`、`reason_code = ORDER_CREATED` 的首条状态历史，再通过 `WalletLedger(FREEZE)` 冻结同额可用余额。任一写入失败时订单、历史、账户余额/冻结额和冻结流水整体回滚。

P2-008 通过 order 模块的 `OrderFunds` 窄契约提供全额扣款、解冻和退款能力：扣款必须引用该订单的冻结流水，退款必须引用该订单的扣款流水；每个操作使用订单号派生的稳定幂等键，重复调用只重放原流水，竞争消费同一冻结金额时最多一个操作成功。资金操作没有用户 HTTP 入口，后续订单/供应商流程只能通过模块契约调用。零价订单不产生资金流水。实现复用 V4/V5 表，未新增或修改 Flyway 迁移。

## 订单查询

登录用户通过 `GET /api/orders/{orderNo}` 查询本人订单详情，通过 `GET /api/orders` 查询本人稳定分页列表；访问他人订单与不存在订单统一返回 HTTP 404 和 `ORDER_NOT_FOUND`。用户列表支持 `skuId`、`status`、精确 `orderNo`、`keyword`、`createdFrom`、`createdTo`、`page`、`size`，服务端始终用当前会话用户覆盖查询范围。

管理员通过 `GET /admin-api/orders/{orderNo}` 和 `GET /admin-api/orders` 查询全部订单，列表额外支持 `userId`。`keyword` 在订单号、国家快照、服务快照和商品名称快照中执行不区分大小写的字面量包含匹配，`%`、`_` 不作为通配符；时间范围为 `[createdFrom, createdTo)`，使用 ISO 本地日期时间。页码从 0 开始，页大小限制为 1–100，统一按 `createdAt DESC, id DESC` 稳定排序。

查询 DTO 使用字段白名单，不返回数据库主键、`idempotency_key`、客户端 IP、供应商成本/ID、失败内部信息或未来号码/短信敏感内容。所有查询事务均为只读，不创建订单、不写状态历史，也不触发冻结、扣款、解冻或退款。

## 订单取消

登录用户通过 `POST /api/orders/{orderNo}/cancel` 取消本人订单，请求必须携带有效 CSRF，JSON 请求体包含非负 `version` 和 1–200 字符、不得含控制/格式字符的 `reason`。访问他人订单与不存在订单统一返回 `ORDER_NOT_FOUND`；未取消订单的版本不一致返回 `ORDER_STATE_CONFLICT`；冻结资金尚未消费的 `CREATED`、`ALLOCATING`、`NUMBER_ALLOCATED`、`WAITING_MESSAGE` 均可进入 `CANCELLED`，其他状态返回 `ORDER_NOT_CANCELLABLE`。

取消事务按“用户行锁 → 本人订单悲观锁”顺序并发保护，在同一事务更新 `CANCELLED`/`cancelled_at`/乐观版本、追加 `USER_CANCELLED` 状态历史并调用 `OrderFunds.unfreeze`。历史保存或资金解冻任一步失败时全部回滚。已取消订单的重复请求直接返回当前安全订单视图，不覆盖原取消原因，也不重复追加历史或解冻；取消与扣款竞争时由 wallet 的冻结流水引用额度保证最多一个资金消费者成功。没有开放任意资金 HTTP 接口，P2-009 GET 的所有权、字段白名单和零副作用边界保持不变。

## 订单状态历史

登录用户通过 `GET /api/orders/{orderNo}/history` 分页查询本人订单状态时间线；访问他人订单与不存在订单统一返回 `ORDER_NOT_FOUND`。管理员对应接口为 `GET /admin-api/orders/{orderNo}/history`。页码从 0 开始，页大小限制为 1–100，统一按 `createdAt ASC, id ASC` 稳定正序排列。

网站响应使用独立字段白名单，不返回订单/日志数据库主键、操作者 ID、trace 或非白名单内部原因；`ORDER_CREATED` 返回固定安全说明，`USER_CANCELLED` 可以返回用户本人提交的受限原因。管理员响应保留原始原因、操作者 ID、操作者类型和 trace 用于审计。两个接口均使用只读事务，不修改订单、状态历史、钱包账户或资金流水；实现复用 V5 `sms_order_status_log`，未新增或修改 Flyway 迁移。

## 用户可见时效与身份信息

网站用户订单详情还可以在消息保护能力启用时调用 `GET /api/orders/{orderNo}/reception`。该接口只读取当前用户自己的订单和号码，并返回受控的号码、有效期和短信分页；响应使用 `no-store`。订单、号码和短信必须同时未超过各自自然有效期，且记录创建时间距当前严格少于 20 分钟；到达 20 分钟边界后按不存在处理。订单列表、订单详情、状态历史、接码页面和前端内存中的复制内容采用同一窗口，前端时钟到期后立即清除页面敏感引用并停止轮询。管理员查询仍可读取业务事实，过期隐藏只影响客户投影，不删除订单、资金、号码、短信、历史或审计。

身份商品接口位于 `/api/identity`，仅在 `apistation.identity.enabled=true` 时注册：

- `GET /api/identity/product`：读取当前价格和币种。
- `POST /api/identity/purchases`：登录用户使用 CSRF 和幂等键购买一条未使用库存；成功响应 `no-store`，返回的身份字段只允许在购买后严格 20 分钟内查看。
- `GET /api/identity/purchases`：只返回当前用户购买后未满 20 分钟的记录；重放已过期幂等键返回 `PURCHASE_EXPIRED`，不会再次读取或扣款。

管理员身份库存接口为 `/admin-api/identity`，要求 `ADMIN`、有效 CSRF（写操作）并同样受 `no-store` 约束：`GET /inventory` 查询、`POST /inventory` 手工添加姓名/身份证号、`POST /inventory/import` 导入受限 `.xlsx`、`DELETE /inventory/{inventoryId}?reason=...` 删除，以及 `GET/PUT /product-config` 读取/修改价格。服务端只保存加密姓名/身份证号和去重摘要，原始值不进入审计；删除只允许未使用库存，已交付记录拒绝删除并永久保留其购买、资金和审计事实。

## 统一供应商契约

P3-001 已在 `com.apistation.provider.api` 建立 `SmsProvider` Java 契约，统一覆盖号码申请、申请状态查询、号码取消/释放和短信拉取。请求只包含本地订单、SKU、国家、服务、运营商、请求标识、幂等键和截止时间；结果统一为外部申请引用、号码、有效期、成本/币种、归一化状态及不可变消息批次。业务模块不接触上游商品字段、原始响应、凭据、SDK DTO 或具体错误码。

失败通过 `SmsProviderFailureType` 和 `SmsProviderRetryDisposition` 映射为不可重试、同供应商重试、切换供应商或先查询对账。可安全重试的读取超时使用 `TIMEOUT`，创建或取消后结果无法确认时使用 `OUTCOME_UNKNOWN`，避免直接重试造成重复资源。统一异常只包含供应商编码、稳定失败类型和可选等待时间，不接受原始上游错误正文或 SDK 异常；号码、短信正文和幂等键的字符串输出均已脱敏。该契约没有 HTTP 入口，不修改订单或钱包，也没有新增 Flyway 迁移。

P3-002 已实现 `MockSmsProvider`，且只在 `dev`、`test` profile 中注册。号码申请使用纯内存并发状态，固定生成 `000000` 前缀的 16 位项目内部测试号码、`0.0000 CNY` 成本和 20 分钟有效期；同一幂等键与相同业务参数重复或并发提交返回同一申请，不同业务参数复用同一键返回 `CONFLICT`。状态查询和取消要求订单号与外部引用同时匹配，取消只改变一次状态，重复取消返回 `ALREADY_CLOSED`。Mock 不访问数据库、Redis 或外部网络，也不会在生产 profile 中注册。

P3-003 已启用 Mock 短信轮询。默认在申请 2 秒后生成一条含测试验证码的短信；到达前返回空消息批次，到达边界后状态变为 `COMPLETED`，重复或并发拉取始终返回相同 `externalMessageId`、正文和 `receivedAt`，不会重复创建。`receivedAfter` 可过滤已消费消息；到达前取消后永不生成短信。延迟、模板和验证码通过 `apistation.provider.mock` 内部配置绑定，模板必须包含 `{code}`，验证码必须为 4–10 位数字；配置对象、消息和批次的字符串输出均隐藏正文和验证码。

P3-004 已支持通过 `apistation.provider.mock.scenario` 稳定选择成功、无库存、申请结果未知、查询超时、消息超时、取消结果未知、临时不可用和受控未知异常。读取超时与临时不可用可以通过 `retry-after` 返回受控等待时间；无库存等明确失败不会生成部分号码或消息，结果未知场景只影响首次响应并保留幂等恢复/终态查询能力。故障模拟不使用真实等待、随机概率、数据库或网络，统一异常不包含号码、正文、验证码、请求标识或幂等键。

P3-005 已实现订单超时调度：按 `(expiresAt,id)` keyset 稳定扫描已超过 V5 `expires_at` 且仍冻结资金的 `CREATED`、`ALLOCATING`、`NUMBER_ALLOCATED`、`WAITING_MESSAGE` 订单，每张订单在独立短事务中按用户行锁→订单悲观锁重查并写入 `EXPIRED`、SYSTEM 历史和幂等解冻。重复/并发扫描只处理一次，单条失败不阻塞后续订单，事务内没有供应商调用。

P3-006 已建立 `message.api.SmsMessageReceiver` 窄入口。接收命令使用供应商编码、稳定外部申请 ID、稳定外部消息 ID、正文和接收时间；正文只在数据库事务外完成 AES-256-GCM 随机 IV 加密和 HMAC-SHA-256 摘要，字符串输出、日志和异常均不包含正文或验证码。短事务按用户行锁→订单锁→号码锁重查，使用 `SHA-256(providerCode + externalMessageId)` 和 V5 `sms_message` 两个唯一约束防重，并原子提交密文消息、`WAITING_MESSAGE → MESSAGE_RECEIVED → COMPLETED` 两条 SYSTEM 历史和 `OrderFunds.debit`。相同消息重复或并发到达只保存、完成和扣款一次；任一状态、历史、消息或资金失败全部回滚。该入口是内部 Java 契约，没有新增 HTTP 接口，P3-007 的事务外 Mock 拉取已直接复用该入口。

P3-007 建立的完整流程已由 P8-002 解耦为生产可用编排。`SmsOrderFlowService` 自身不启用数据库事务，按“短事务准备→事务外申请→短事务持久化→事务外可选状态查询/消息拉取→P3-006 接收”的顺序推进 `CREATED → ALLOCATING → NUMBER_ALLOCATED → WAITING_MESSAGE → MESSAGE_RECEIVED → COMPLETED`。流程通过 `SmsProviderRegistry` 选择 Spring 唯一候选或显式 `@Primary` 适配器，并由通用注册服务校验 V3 活动记录；零个/歧义候选失败关闭。状态查询和消息轮询是否执行由 `SmsProviderCapabilities` 决定，不再把 Mock 能力当作所有供应商前提。V5 尝试和号码保护、短事务锁顺序、消息去重及资金完成规则保持不变。

并发持久化还会按订单→供应商尝试→号码顺序锁定并重查：若晚到线程发现同一申请已成功且订单已由另一线程完成，只有供应商、外部申请 ID 和号码 HMAC 全部匹配时才按幂等重放返回；不会把 SUCCESS 申请误标失败，也不会新增号码、短信或扣款。

无库存等明确失败进入 `FAILED` 并在同一订单事务解冻；临时异常、查询/拉取超时和申请结果未知保持可恢复非终态及冻结资金，后续按稳定请求继续处理或先对账。通用 `apistation.provider.flow` 调度在 dev 默认启用、prod 默认关闭；Mock 仍只在 dev/test 注册并不处理终态订单。取消和订单到期先完成本地终态与精确解冻，P8-007 的独立释放任务随后用短事务抢占号码、在事务外调用上游，并把明确成功、明确失败和结果未知分别落库。详细 Mock 自动化覆盖见 [P3_MOCK_FLOW_TEST_MATRIX.md](./docs/testing/P3_MOCK_FLOW_TEST_MATRIX.md)。

## 供应商配置和密钥管理

P4-001 已建立供应商无关的生产凭据边界，P8 在该边界上接入固定鲁班适配器。`ProviderCredentialProperties` 只绑定启用状态、供应商编码、活动/上一版本号及对应的环境变量引用名，不绑定秘密值；引用名必须属于 `APISTATION_PROVIDER_SECRET_<规范化供应商编码>_<槽位>` 命名空间。`ProviderCredentialVault` 只在 `prod` profile 且显式启用时注册，关闭时不创建运行时凭据容器。

P8-003 已在该凭据边界上新增鲁班 HTTP Client，P8-005 又以 prod 条件 Bean 注册 `LubanSmsProvider`。生产基址固定为 `https://lubansms.com/v2/api/`，仅允许文档冻结的七个验证码接收/目录端点，禁止重定向和动态上游 URL。客户端强制连接/请求超时、1 KiB–1 MiB 响应上限、JSON 对象/重复键/尾随内容/嵌套与字段长度约束；只读调用与购买/释放副作用调用使用不同失败语义，后者出现超时、5xx 或无法确认响应时进入 `OUTCOME_UNKNOWN`，不能自动重放。APIKEY 只经 `ProviderCredentialVault` 活动槽短时使用，不进入普通配置、日志或异常。

P8-004 已把 V3 `provider_product_mapping` 接入供应商尝试创建。除 Mock 外，每个供应商与本地 SKU 必须精确存在一条活动映射；零条或多条会在上游调用前使订单明确失败并解冻。V11 为尝试增加 `external_product_code_snapshot`、`provider_cost_snapshot`、`currency_snapshot` 并登记固定 `LUBAN` 供应商：映射 ID、鲁班 `service_id`、四位成本和币种在尝试创建时锁定，后续停用或变价不会改写历史。内部目录读取只把 `countries/List` 解析成候选，不覆盖国家主数据或自动写映射；服务目录以显式空页结束并受页数上限约束，重复 ID、金额精度漂移和未知结构均失败关闭。

P8-005/P8-006 把快照映射为鲁班 `getNumber`，兼容数字/字符串 `request_id`，号码继续走既有加密、掩码与摘要保护；成本只取尝试快照，币种和号码有效期必须显式配置。鲁班能力声明为“支持取消、无独立状态查询、支持轮询”，`getSms` 的 `wait/success/wrong_status` 使用严格矩阵；成功响应生成不含验证码明文的稳定消息 ID，进程内首次观测时间缓存最多 10000 条，跨重启最终仍由数据库唯一键保证只保存、完成和扣款一次。

P8-007 新增 `apistation.provider.release` 任务。它只扫描本地已取消/过期/失败且号码仍为 `ACTIVE` 的事实，以 `ACTIVE → RELEASE_REQUESTING` 短事务抢占，事务外调用 `setStatus?status=reject`，再分别写 `RELEASED`、`RELEASE_FAILED` 或 `RELEASE_OUTCOME_UNKNOWN`；中途崩溃保留 `RELEASE_REQUESTING`，这些非确定状态都不会被后台盲重试。受 ADMIN 保护的 `GET /admin-api/providers/luban/reconciliations` 合并本地待对账事实和受控 `smsHistory` 页，只以 APIKEY 派生的 HMAC 摘要相关联，不返回订单号、上游请求号、号码或验证码，并写既有操作审计。

P8-008 已完成本地部分：`lubanHealthIndicator` 用只读 `getBalance` 严格验证余额格式并缓存 30 秒，健康详情只含固定供应商编码；调用计入低基数 `apistation.provider.call{operation=GET_BALANCE}`，由既有供应商连续失败告警采样。真实隔离 MySQL V11 和授权鲁班最小费用联调尚未执行，不能把当前代码状态视为已生产切换。

V15 新增好租码（`HAOZHUMA`）验证码接收适配器。它只实现文档规定的登录取 token、`getPhone` 取号、`getMessage` 轮询短信和 `cancelRecv` 释放；本地 SKU 的 `external_product_code` 必须是好租码项目 `sid`，不支持通用关键词短信。生产基址只允许文档列出的 `https://api.haozhuma.com/sms/` 或 `https://api.haozhuyun.com/sms/`，适配器默认注册为 `INACTIVE`，启用前需先配置映射并由管理员显式激活。

好租码凭据继续走现有 `ProviderCredentialVault`，活动秘密环境变量的值格式为 `username:password`（只写入部署平台/进程环境，不写入 YAML、数据库、日志或前端）；同时设置 `APISTATION_PROVIDER_CREDENTIALS_PROVIDER_CODE=HAOZHUMA`、活动秘密引用 `APISTATION_PROVIDER_SECRET_HAOZHUMA_ACTIVE`、`APISTATION_PROVIDER_HAOZHUMA_ENABLED=true` 和明确的币种/号码 TTL。切换供应商时只启用与凭据编码匹配的适配器，不能让 Luban 与 Haozhuma 共用同一活动凭据槽。

当前实际秘密由 `SystemEnvironmentProviderSecretResolver` 直接从当前进程操作系统环境读取，不接受 YAML、Spring 属性源或数据库 `provider.credential_ciphertext` 作为隐式降级来源。启用后，缺失、空白、少于 16 字符、超过 16384 字符、含 NUL，或与 `DB_PASSWORD`、`REDIS_PASSWORD`、`APISTATION_MESSAGE_PROTECTION_ENCRYPTION_KEY` 相同都会使应用启动失败；错误和对象字符串只返回固定脱敏信息。秘密仅在调用回调期间以 `char[]` 暂存，回调正常返回或抛出异常后都会清零。

活动版本用于后续真实适配器的新请求；可选上一版本只能按明确版本读取，用于轮换兼容，且引用名和版本都必须与活动槽不同。P4-001 没有新增 HTTP API、依赖或 Flyway，也没有写入 V3 凭据列。

产品开发顺序已调整：首个真实供应商已经固定为鲁班，并由 P8 在现有环境变量凭据边界上完成本地适配；P8-008 的真实 MySQL/鲁班授权联调仍待完成。当前不提供网页供应商配置、启停或 APIKEY 录入接口，前端也不规划 `/setup` 页面。若未来新增网页录入，必须先建立专用后端契约、权限、审计、迁移和真实门禁，秘密只能在服务端转换为独立主密钥保护的版本密文或部署平台 Secret Manager 引用；不得写入普通 `config_json`、日志或响应，主密钥也不得复用数据库、Redis 或短信保护密钥。当前环境变量凭据容器继续作为安全基础设施和部署选项保留。

## API 客户端、请求签名和防重放

P6-001 已实现网站会话用户对本人 API 客户端的自助管理：

- `POST /api/api-clients`：携带 `currentPassword` 创建客户端，返回 HTTP 201；完整 Secret 仅在本次成功响应展示。
- `GET /api/api-clients`、`GET /api/api-clients/{clientId}`：只查询本人客户端，支持关键词、状态和稳定分页，不返回 Secret、哈希或密文。
- `POST /api/api-clients/{clientId}/secret/reset`：携带当前 `version`、`currentPassword`、原因和可选新到期时间轮换 Secret；旧 Secret 立即失效，新 Secret 仅本次展示，禁用客户端可通过重置重新激活。
- `POST /api/api-clients/{clientId}/disable`：携带当前 `version`、`currentPassword` 和原因停用 ACTIVE 客户端。
- `PUT /api/api-clients/{clientId}/ip-whitelist`：携带当前 `version`、`currentPassword`、`ipWhitelist` 数组和原因修改本人客户端来源范围；禁用/到期客户端可维护配置但不会重新激活。

所有写请求要求有效 CSRF；创建、Secret 重置、停用和 IP 白名单修改还会在任何凭据生成或状态写入前通过 `auth.api.CurrentPasswordVerifier` 校验当前密码。密码字段最长 72 字符、只写且对象字符串固定脱敏，不进入应用命令、审计或响应。所有客户端管理成功与错误响应均设置 `Cache-Control: no-store`。Client ID 与 Secret 使用 `SecureRandom` 生成；数据库保存委托式 BCrypt 验证值，以及使用随机 IV AES-256-GCM 保护的带版本密文，AAD 绑定用户 ID、Client ID、载荷版本和主密钥版本。创建/重置/禁用成功状态与脱敏审计同事务，所有权不匹配按不存在处理，乐观版本使并发重置或禁用只有一个请求成功。

生产 Secret 保护默认关闭。启用时设置 `APISTATION_API_CLIENT_SECRET_PROTECTION_ENABLED=true`，并提供活动主密钥和版本；主密钥必须是 Base64 编码的 32 字节独立随机材料，不能复用数据库、Redis、短信保护或供应商秘密。轮换期间可提供上一主密钥/版本，完成客户端密文迁移或轮换后再移除上一槽。V6 旧客户端没有 V9 密文，签名认证会统一拒绝并要求网站端先重置 Secret。

P6-002 新增独立无状态签名链和最小 `GET /open-api/v1/ping` 认证探针，P6-004 至 P6-007 已在同一链上增加商品列表/详情、创建/查询/取消订单、短信分页和余额查询；网站 Session/角色不能替代签名。签名能力默认关闭；启用时设置 `APISTATION_OPENAPI_SIGNATURE_ENABLED=true`，并同时安全启用上述客户端 Secret 保护。每个请求必须且只能携带一次以下请求头：

```text
X-Api-Client-Id
X-Api-Timestamp
X-Api-Nonce
X-Api-Signature-Version: AS-HMAC-SHA256-V1
X-Api-Signature
```

v1 待签名规范串为八行 UTF-8 文本：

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

查询参数按 UTF-8 百分号解码，再只保留 RFC 3986 非保留字符并使用大写百分号编码，最后按编码后的名称和值排序；重复键保留，没有 `=` 的参数按空值处理，`+` 是字面加号而不是空格。路径使用服务端收到的原始编码路径，因此调用方和网关不能在签名后重写路径。用完整 Client Secret 作为 HMAC-SHA256 密钥，对规范串计算摘要并把 `X-Api-Signature` 编码为 64 位小写十六进制。

时间戳默认允许服务器当前时间前后 5 分钟；nonce 只能由 16 至 128 个字母、数字、下划线或连字符组成，并按 Client ID 原子保留 15 分钟。同一客户端重复或并发使用同一 nonce 只接受一次，不同客户端互不影响。正文默认最多 1 MiB。未知/禁用/到期/旧客户端、错误密钥版本、签名错误、超时和重放统一返回 401 `OPENAPI_AUTHENTICATION_FAILED`；认证数据库不可用返回 503，超大正文返回 413，均不返回内部原因并设置 `no-store`。

nonce 复用 V6 `biz_idempotency_record`，只保存规范请求 SHA-256，不保存签名、Secret 或正文；过期记录按配置定时分批清理。P6-002 没有新增或修改 Flyway，V1-V9 保持不变。

P6-003 在同一认证链增加 IP 白名单。白名单复用 V6 `api_client.ip_whitelist_json`，是最多 64 项的规范字符串数组；支持精确 IPv4/IPv6 和 CIDR，自动去重并拒绝 DNS、区域 ID、IPv4 映射 IPv6、带主机位网段、`/0` 以及前导零等含糊格式。IPv4 返回十进制点分格式，IPv6 返回八组小写十六进制确定格式；满前缀会归一为精确地址。数据库旧行空值和显式 `[]` 均表示允许全部，以保持升级兼容，生产客户端应主动配置最小来源范围。

来源 IP 在签名有效后、nonce 保留前检查：拒绝请求统一返回 401 `OPENAPI_AUTHENTICATION_FAILED`，不会消耗该 nonce；nonce 条件插入仍会复查客户端版本，挡住白名单并发修改后的旧快照。应用只信任 Servlet `remoteAddr`，明确忽略 `X-Forwarded-For` 和 `Forwarded`。直连部署可直接配置调用方地址；反向代理部署必须由受控容器正确改写 `remoteAddr`，当前尚未实现应用内受信代理网段和可信转发链解析。

白名单修改要求网站会话、本人所有权、CSRF、当前乐观版本和受控原因。成功 JSON/版本与 `API_CLIENT_IP_WHITELIST_UPDATE` 审计同事务，审计只保留变更前后条目数和脱敏原因，不保存 IP/CIDR 明细；审计失败会整体回滚。客户端列表和详情只返回规范化 `ipWhitelist`，仍不返回 Secret、哈希或密文。P6-003 没有新增迁移，V1-V9 保持不变。

P6-004 新增两个版本化、只读的开放商品端点：

- `GET /open-api/v1/products`：支持 `countryCode`、`serviceCode`、`operatorCode`、`currency` 公开编码精确组合筛选；编码去除首尾空白并转大写。`page` 默认 0，`size` 默认 20 且只能为 1–100，按 `sortNo ASC, id ASC` 稳定分页。
- `GET /open-api/v1/products/{skuCode}`：SKU 编码同样规范化；不存在、下架、软删除或关联国家/服务不可用统一返回 404 `PRODUCT_SKU_NOT_FOUND`。

两个端点都必须通过完整 v1 签名、来源 IP 白名单和 nonce 防重放链，网站 Session 不能替代 API 客户端认证。响应只返回 `skuCode`、国家/服务/运营商公开编码、国家/服务名称、固定四位小数字符串 `salePrice`、`currency`、`validitySeconds`、`dailyLimitPerUser` 和固定 `availability: SELLABLE`；不返回数据库 ID、内部状态/版本/删除位、排序号、成本或供应商字段。`SELLABLE` 只表示本地 SKU、国家和服务当前可售，不承诺上游实时库存。

`openapi` 通过 `product.api.SellableProductReader` 窄契约复用既有可售判断，不依赖 product 的 internal、Web DTO 或 JPA 实体。商品查询不申请号码、不创建订单、不冻结或扣减资金，也不访问供应商；除认证链既有的 nonce/最近使用时间外不产生业务写入。P6-004 没有新增依赖或迁移，V1-V9 保持不变。

P6-005 新增版本化开放下单端点：

```http
POST /open-api/v1/orders
Content-Type: application/json

{"skuCode":"PUBLIC-SKU-CODE","idempotencyKey":"customer-business-key"}
```

请求必须通过完整 v1 签名、来源 IP 白名单和 nonce 防重放链，正文摘要必须按实际发送的原始 UTF-8 JSON 字节计算。`idempotencyKey` 是订单生命周期内的业务幂等键，与每次认证请求都应变化的 `X-Api-Nonce` 分离。所有归属于同一用户的 API Client 共享用户范围业务幂等：首次创建返回 HTTP 201，相同用户/键/SKU 的顺序、并发或跨客户端重放返回 HTTP 200，同键改用其他 SKU 返回 HTTP 409 和 `ORDER_IDEMPOTENCY_CONFLICT`。

响应 `data` 只含 `orderNo`、`skuCode`、`countryCode`、`serviceCode`、`serviceName`、固定四位小数字符串 `salePrice`、`currency`、`status`、`expiresAt` 和 `createdAt`；不含数据库 ID、用户 ID、版本、业务幂等键、供应商、号码或短信字段。`openapi` 通过 `order.api.CustomerOrderCreator` 调用既有 `OrderCreationService`，并通过 `product.api.ProductSkuIdentityReader` 解析公开编码；用户 `FOR UPDATE` 是创建事务第一条数据库操作，锁后再做商品解析和幂等重查，以适配 MySQL `REPEATABLE_READ` 并发可见性。创建复用可售、日限额、商业快照、首条状态历史和单次资金冻结，生产状态只到 `CREATED`，不会申请号码或访问供应商。P6-005 没有新增依赖或迁移，V1-V9 保持不变。

P6-006 新增版本化开放订单详情和短信端点：

- `GET /open-api/v1/orders/{orderNo}`：按签名 Principal 的用户 ID 查询本人订单；他人订单和不存在订单统一返回 404。响应只含 `orderNo`、公开 SKU/国家/服务字段、四位小数价格、币种、状态，以及 `allocatedAt`、`messageReceivedAt`、`completedAt`、`cancelledAt`、`expiresAt`、`createdAt`、`updatedAt` 等公开时间点。
- `GET /open-api/v1/orders/{orderNo}/messages?page=0&size=20`：`page` 从 0 开始，`size` 只能为 1–100；签名规范串中的查询部分按通用规则生成，例如这里为 `page=0&size=20`。响应 `items` 只含 `content`、可空 `verificationCode`、`receivedAt`，并含 `page`、`size`、`totalElements`、`totalPages`；按 `received_at ASC, id ASC` 稳定分页，等待中且尚无短信的订单返回空页。

两个 GET 都复用同一签名、IP 与 nonce 链，不接受网站 Session。`openapi` 只调用 `order.api.CustomerOrderReader`、`message.api.CustomerSmsMessageReader`；所有权在数据库查询中下推，不返回数据库 ID、用户/版本/幂等键、号码、密文、HMAC、去重键、外部消息 ID 或供应商字段。短信查询在短只读事务内取得密文快照，事务提交后才解密，不触发供应商申请/查询/拉取、状态机或资金业务写入。

生产短信保护仍默认关闭。启用受控短信读取时提供 `APISTATION_MESSAGE_PROTECTION_ENABLED=true` 和独立的 Base64 32 字节 `APISTATION_MESSAGE_PROTECTION_ENCRYPTION_KEY`；活动版本由 `APISTATION_MESSAGE_PROTECTION_KEY_VERSION` 指定，兼容默认 `v1`。轮换窗口可成对提供上一密钥和 `APISTATION_MESSAGE_PROTECTION_PREVIOUS_KEY_VERSION`，活动/上一槽必须不同。新写号码、正文和验证码使用带版本 AAD 的 `v2:` AES-256-GCM，V10 明确保存密钥版本并兼容原 V5 `v1:` 密文；未知版本、认证失败或保护未启用统一返回 503 `MESSAGE_PROTECTION_UNAVAILABLE`，绝不降级返回密文或明文占位。消息密钥不得复用数据库、Redis、API Client 或供应商秘密。

P6-007 新增版本化开放取消与余额端点：

```http
POST /open-api/v1/orders/{orderNo}/cancel
Content-Type: application/json

{"reason":"customer requested cancellation"}
```

取消请求不接收数据库 `version`，原因去除首尾空白后必须为 1–200 字符且不能包含控制/格式字符。`openapi` 通过 `order.api.CustomerOrderCanceller` 调用既有 `OrderCancellationService`：固定先锁用户，再锁本人订单，以锁定行当前版本重查并执行状态机。只允许 `CREATED`、`ALLOCATING`、`NUMBER_ALLOCATED`、`WAITING_MESSAGE`；首次取消同事务写一条 `CANCELLED` 历史并精确执行一次 `UNFREEZE`，响应 `replayed: false`。已取消订单再次调用返回相同状态/取消时间和 `replayed: true`，不覆盖首次原因或重复解冻；其他终态返回 409。他人订单与不存在统一 404。

```http
GET /open-api/v1/wallet/balance?currency=CNY
```

币种可省略并默认 CNY，输入必须为三位字母且在服务端规范化为大写。`wallet.api.CustomerWalletBalanceReader` 复用既有 `WalletBalanceReader`，只查询当前 Principal 用户的既有账户；账户不存在返回 404 `WALLET_ACCOUNT_NOT_FOUND`，查询不会隐式开户。响应 `data` 只含 `currency`、`availableBalance`、`frozenBalance`、`totalBalance`，金额均为固定四位小数字符串，不含账户/用户 ID、状态、版本或流水。

两个端点都复用完整签名、IP 和 nonce 链，不接受网站 Session。取消并发或与短信完成竞争沿用户锁→订单锁顺序串行化，冻结资金只会由单次解冻或扣款之一消费；取消不调用 Mock/真实供应商，也不释放上游号码。P6-007 无新依赖、生产配置或 Flyway，V1-V10 保持不变。

P6-008 不新增业务端点，在完整签名、来源 IP 和 nonce 保留成功后，按当前 API Client 的 `rateLimitPerMinute` 执行 Redis 固定 60 秒窗口限流。Redis Lua 在版本化客户端键上原子递增，首次计数设置 TTL；不同客户端互不占用额度，多实例共享同一结果。阈值内响应包含：

```text
X-RateLimit-Limit: 客户端每分钟上限
X-RateLimit-Remaining: 当前窗口剩余次数
X-RateLimit-Reset: 当前窗口重置前的剩余秒数
```

首次超限返回 HTTP 429 `OPENAPI_RATE_LIMIT_EXCEEDED`，并增加同为剩余秒数的 `Retry-After`。限流位于 nonce 之后，因此 429 已消费本次 nonce，重试必须生成新 nonce 和签名；无效签名或来源 IP 不进入限流。Redis 不可用时失败关闭为 HTTP 503 `OPENAPI_RATE_LIMIT_UNAVAILABLE`，不会用单实例内存计数绕过保护。

已认证请求在响应完成后追加 V6 `api_request_log`，覆盖成功、业务错误、404/500、429 和限流 503；无效认证不建立客户身份，因此不写客户调用日志。日志使用独立短事务，写入失败不会回滚订单、资金或改变 HTTP 结果。持久化内容限于随机内部 trace、请求关联 ID、客户端/用户 ID、方法、路由模板、Servlet 远端地址、状态、稳定业务码、成功标志、耗时和规范请求 SHA-256；未匹配地址固定为 `/open-api/unmatched`。不保存签名头、Secret/密文/验证哈希、Authorization、查询/正文、响应、业务幂等键、号码、短信、验证码或供应商异常。

生产配置默认启用 `APISTATION_OPENAPI_RATE_LIMIT_ENABLED` 与 `APISTATION_OPENAPI_REQUEST_LOG_ENABLED`，dev/test 默认关闭，便于按需启动外部依赖；两项只在开放签名链启用时生效。紧急关闭限流会降低生产保护强度，应配合受控变更和监控；关闭日志只停止新记录，不得删除既有审计事实。P6-008 复用 V6 限额字段、日志表和索引，无新依赖或迁移，V1-V10 保持不变。

P6-009 增加客户专用 OpenAPI 分组：

- JSON 规范：`GET /v3/api-docs/customer-v1`
- Swagger UI：打开 `/swagger-ui.html` 后选择 `ApiStation Customer Open API v1`
- 分组只包含当前 8 个 `/open-api/v1/**` 业务操作，完整描述五个 AS-HMAC 请求头、公开请求/响应 schema、公共错误、429/503 及实际限流响应头。
- Client Secret 不属于传输请求头，也不会作为 OpenAPI security scheme 或示例值进入 Swagger UI；Swagger UI 不会自动计算动态签名。实际调用应使用离线客户端实现。
- 生产只有显式设置 `OPENAPI_ENABLED=true` 才暴露 Springdoc JSON/UI；该开关不启用开放业务 API，也不会绕过签名、IP 白名单、nonce 或限流。

[完整签名说明与可直接运行的 Java 21 示例](./docs/openapi/README.md)覆盖无正文 GET 和 JSON POST。示例只从当前进程环境读取 Client ID/Secret，不接受 Secret 命令行参数，也不打印规范串、签名或凭据；其查询规范化和 HMAC 已由测试与服务端 `OpenApiRequestCanonicalizer` 交叉验证。

文档契约可独立复验：

```powershell
.\mvnw.cmd -q '-Dtest=OpenApiDocumentationIntegrationTests,OpenApiDocumentationDisabledIntegrationTests,OpenApiExampleContractTests' test
```

P6-009 没有新增依赖、配置键或 Flyway；V1-V10 保持不变。

P6-010 已完成阶段 6 总回归审计，并将凭据、签名/五头、nonce、IP、所有权、业务幂等、资金竞争、限流、日志、文档和示例分别映射到常规与真实依赖门禁。后续修改开放 API 时从[客户开放 API 回归矩阵](./docs/openapi/REGRESSION_MATRIX.md)选择受影响套件；当前测试总数和最近门禁结果仍以根目录 `开发日志.md` 第 1 节为准。P6-010 只补充测试与验证入口，没有新增生产路由、配置、依赖或迁移。

## 接口频率、黑名单和风险事件

P7-001/P7-002 复用 V7 `risk_rule` 与 `risk_event` 提供可配置的固定窗口频率风控和显式黑名单。频率规则为 `RATE_LIMIT`/`LIMIT`；黑名单为 `BLACKLIST`/`REJECT`。两者支持 `GLOBAL`、`USER`、`IP`、`API_CLIENT` 作用域、HTTP 方法、安全 Spring 路径模板、优先级和风险级别，`PRODUCT` 仍明确拒绝。黑名单目标先规范化，再以带作用域前缀的 SHA-256 摘要写入条件 JSON；管理响应和审计只返回摘要，不保存原始目标。

管理端接口统一位于 `/admin-api/risk`，仅允许 ADMIN；创建、更新和启停要求有效会话、CSRF、当前 `version` 与原因，并写受控操作审计：

- `POST /admin-api/risk/rate-limit-rules`：创建规则。
- `GET /admin-api/risk/rate-limit-rules/{ruleId}`：查询详情。
- `GET /admin-api/risk/rate-limit-rules`：按关键词、作用域、状态分页查询。
- `PUT /admin-api/risk/rate-limit-rules/{ruleId}`：按乐观版本更新条件。
- `PATCH /admin-api/risk/rate-limit-rules/{ruleId}/status`：启用或停用。
- `POST /admin-api/risk/blacklist-rules`、`GET /admin-api/risk/blacklist-rules/{ruleId}`、`GET /admin-api/risk/blacklist-rules`：创建、详情和分页查询黑名单。
- `PUT /admin-api/risk/blacklist-rules/{ruleId}`、`PATCH /admin-api/risk/blacklist-rules/{ruleId}/status`：按乐观版本更新或显式解除黑名单；更新时不提供目标且作用域不变可保留原摘要。
- `GET /admin-api/risk/events`：按规则、用户、来源 IP、状态分页查询脱敏事件。
- `PATCH /admin-api/risk/events/{eventNo}/status`：将 `OPEN` 事件处理为 `HANDLED` 或 `IGNORED`，记录操作人、时间、备注和受控审计；事件行使用悲观锁，竞争处置只允许一个终态。

运行时先在短只读事务中取得活动黑名单并优先判定，再读取频率规则并在事务结束后执行 Redis Lua 原子计数。黑名单命中和频率超限都必须先用独立短事务写入风险事件：黑名单返回 HTTP 403 `RISK_BLACKLISTED` 和 `X-Risk-Event-Id`，不返回 `Retry-After`；频率超限返回 HTTP 429 `RISK_RATE_LIMIT_EXCEEDED`、`Retry-After` 和事件号。数据库、Redis 或事件写入不可用时返回 HTTP 503 `RISK_CONTROL_UNAVAILABLE`，不以内存计数降级。网站请求在会话用户刷新后判定；OpenAPI 在签名、来源 IP、nonce 和既有每 Client 限流后判定。

Redis 键、黑名单目标和事件主体只保存 SHA-256；事件详情只保存规则、配置方法/路径模板、作用域、计数和可选请求 ID 等白名单字段，不保存查询、正文、签名、Secret、实际资源路径、号码或短信。来源地址只使用 Servlet `remoteAddr`，不信任请求方提供的转发头。`/admin-api/risk/**` 排除自身运行时规则，以便管理员处理事件并停用误伤规则；解除规则不会删除历史事件。

生产默认启用 `APISTATION_RISK_RATE_LIMIT_ENABLED`，dev/test 默认关闭；该兼容开关当前注册统一 `RiskRequestGuard`，因此同时控制黑名单和频率运行时判定。关闭只停止运行时判定，不删除规则或事件，并会降低生产保护强度。当前测试总数、真实门禁与清理结果以根目录 `开发日志.md` 第 1 节为唯一事实来源。

## 权限规则

Spring Security 当前使用失败关闭的路径矩阵：

| 路径 | 权限 |
| --- | --- |
| 精确 `POST /api/auth/register`、`POST /api/auth/login` | 匿名，且仅这两个 POST 忽略 CSRF |
| `GET /api/auth/csrf` | 匿名，Token 绑定当前会话 |
| `GET /actuator/health`、`GET /actuator/info` | 匿名，仅返回受限健康和安全元数据 |
| `GET /actuator/metrics`、`GET /actuator/metrics/**` | 仅 `ADMIN`，用于受控诊断低基数业务与运行时指标 |
| `GET /v3/api-docs/**`、`GET /swagger-ui/**` | 匿名；生产环境默认通过配置关闭 |
| `/api/**` | 已登录网站用户 |
| `/admin-api/**` | 具有 `ADMIN` 角色 |
| `GET /open-api/v1/ping` | 有效 API 客户端 v1 签名和来源 IP 白名单；无状态，不接受网站 Session 替代 |
| `GET /open-api/v1/products`、`GET /open-api/v1/products/{skuCode}` | 有效 API 客户端 v1 签名和来源 IP 白名单；只返回可售公开目录 |
| `POST /open-api/v1/orders` | 有效 API 客户端 v1 签名和来源 IP 白名单；公开 SKU、用户范围业务幂等，创建并冻结到 `CREATED` |
| `GET /open-api/v1/orders/{orderNo}` | 有效 API 客户端 v1 签名和来源 IP 白名单；只返回本人订单公开详情 |
| `GET /open-api/v1/orders/{orderNo}/messages` | 有效 API 客户端 v1 签名和来源 IP 白名单；本人订单短信稳定分页并受控解密 |
| `POST /open-api/v1/orders/{orderNo}/cancel` | 有效 API 客户端 v1 签名和来源 IP 白名单；本人订单服务端锁后幂等取消并单次解冻 |
| `GET /open-api/v1/wallet/balance` | 有效 API 客户端 v1 签名和来源 IP 白名单；只读本人指定币种余额且不隐式开户 |
| 其他 `/open-api/**` | 即使签名有效也因尚无对应业务路由而失败关闭 |
| 其他未声明路径 | 全部拒绝 |

路径规则之外已经启用 `@PreAuthorize` 方法级授权。过滤器层和方法级的未认证请求统一返回 HTTP 401、`COMMON_UNAUTHORIZED`；已认证但无权限统一返回 HTTP 403、`COMMON_FORBIDDEN`，响应不包含异常详情并设置 `Cache-Control: no-store`。系统不会创建默认管理员账号，管理员身份必须通过受控的数据或后台流程绑定有效 `ADMIN` 角色。

## 配置文件

| 文件 | 用途 |
| --- | --- |
| `application.yml` | 所有环境共享的基础配置 |
| `application-dev.yml` | 本地开发环境，默认启用 |
| `src/test/resources/application-test.yml` | 自动化测试环境，使用 H2，仅测试时加载 |
| `application-prod.yml` | 生产环境，只从环境变量读取敏感连接信息 |

## 数据库初始化脚本

项目根目录的 `ApiStation.sql` 是 MySQL 8 历史整体设计参考，包含用户权限、商品、钱包、订单、供应商、短信、开放 API、风控和审计表，但不含 V12/V13，不能作为当前完整建库入口。应用实际使用 `src/main/resources/db/migration` 中的 Flyway V1–V13，不直接执行整体参考脚本。

V1–V13 已在全新随机隔离 MySQL 8.0.44 库验证通过，可建立 30 张业务表并写入基础角色权限数据；V11 新增鲁班固定供应商记录和供应商尝试快照，V12 增加用户认证版本，V13 新增身份商品配置、加密库存和购买事实。V9 为 `api_client` 增加 Secret 保护列，V10 为号码、短信正文和验证码密文增加消息保护密钥版本。已经在共享环境执行过的迁移文件不得修改，后续变化必须新增更高版本迁移。

## 数据库备份与隔离恢复

`ops/database` 提供 MySQL 8 事务一致逻辑备份、独立密钥 HMAC-SHA256 v2 清单、同一已校验文件句柄恢复、到期文件成对清理和真实恢复演练门禁。恢复入口固定拒绝当前业务库名称以及包含表/视图、例程、事件或触发器的目标；备份无法收紧 Windows ACL、文件为重解析点或认证/完整性不符时均失败关闭。数据库密码和清单认证密钥只从当前子进程环境读取且禁止复用，不是脚本参数，也不会进入清单或输出。

完整的最小权限、仓库外路径、保留期、恢复确认、失败清理和演练步骤见 [ops/database/README.md](./ops/database/README.md)。这些脚本不修改 Flyway 迁移，也不承担生产切流或部署回滚；生产恢复应先恢复到新库，验证后再由后续部署/回滚流程决定切换。

## 本地性能和并发基线

`ops/performance` 提供 P7-006 可重复本地基线入口。既有容量结果是在当时 V1–V11 候选上形成的历史基线；后续执行会对随机隔离库使用当前连续 Flyway，再启动真实 HTTP 应用，测量订单写入/读取，并验证同幂等键并发重放、并发取消、余额竞争、订单历史、单次冻结/解冻和余额守恒。Redis 场景直接复用 OpenAPI 与风控现有 Lua 计数器，测量热键和多主体隔离，并核对允许/拒绝数量、TTL、原子计数和键清理。V12/V13 未改变容量场景，但部署前如以新 schema 重新承诺容量，仍应在目标拓扑重跑。

阈值是本机可复现回归基线，不是生产容量承诺。成功报告仅写入 `target/performance`，字段由固定白名单限制为环境版本、场景、聚合吞吐/分位延迟/稳定错误类型、测试 JVM 进程 CPU/归一化 CPU、峰值堆和布尔不变量，不包含数据库名、连接地址、账号、密码、业务 ID、请求 ID 或异常正文。独立 MySQL/Redis 服务端资源不在 JVM 采样范围内，必须在生产拓扑确定后另行测量。隔离目标、安全边界、环境变量和执行命令见 [ops/performance/README.md](./ops/performance/README.md)。

## 部署与回滚

`ops/deployment` 提供不绑定云厂商或进程管理器的 release staging、制品 SHA-256 校验、health/readiness 晋级、上一版本状态和一次性应用回滚。部署根目录必须位于仓库外并逐字确认；脚本不接收或输出数据库密码、Redis 密码、API 主密钥、供应商 Secret 或 Token，不修改数据库、不执行 Flyway 降级，也不删除旧 release。候选应用由部署平台在独立槽启动并通过当前子进程环境注入配置/Secret，平台负责灰度流量、连接排空、进程生命周期和反向代理切换。

完整步骤、迁移顺序、健康门禁、回滚边界和可重复安全契约见 [ops/deployment/README.md](./ops/deployment/README.md)。

## 上线验收

`ops/release` 把 P7-009 的项目内核心验收固化为 Source/Final 两级失败关闭门禁：核对 Java 21 构建、生产外部配置、health/metrics/告警、当前连续 Flyway V1–V13、功能/权限/资金与运维测试入口、仓库残留；Final 模式再验证可执行 JAR 内容与 SHA-256、Surefire 结果和最终敏感数据扫描。报告只写入 `target/release-acceptance`，字段固定为检查编号/状态、聚合测试数、JAR 摘要和预定义外部前置项。

门禁只会给出 `softwareReleaseCandidate=ACCEPTED`，并固定保持 `productionCutover=NOT_AUTHORIZED`：它不连接或修改数据库/Redis，不启动服务，不执行生产部署、恢复、迁移、切流或回滚。HTTPS/受信代理、生产 Secret 管理、最小权限账号、会话/路由拓扑、集中告警日志、制品证明/不可变存储和真实供应商首次配置仍须由明确平台与授权流程关闭。执行方法、报告白名单和失败回退见 [ops/release/README.md](./ops/release/README.md)。

开发环境支持以下环境变量：

```text
SERVER_PORT
DB_URL
DB_USERNAME
DB_PASSWORD
REDIS_HOST
REDIS_PORT
REDIS_PASSWORD
REDIS_DATABASE
RUN_MYSQL_INTEGRATION_TEST
RUN_REDIS_INTEGRATION_TEST
RUN_DEPENDENCY_HEALTH_INTEGRATION_TEST
RUN_MYSQL_REGISTRATION_INTEGRATION_TEST
RUN_MYSQL_LOGIN_INTEGRATION_TEST
RUN_MYSQL_ACCOUNT_INTEGRATION_TEST
RUN_MYSQL_COUNTRY_INTEGRATION_TEST
RUN_MYSQL_SERVICE_INTEGRATION_TEST
RUN_MYSQL_SKU_INTEGRATION_TEST
RUN_MYSQL_WALLET_INTEGRATION_TEST
RUN_MYSQL_WALLET_TRANSACTION_INTEGRATION_TEST
RUN_MYSQL_WALLET_RECHARGE_INTEGRATION_TEST
RUN_MYSQL_ORDER_CREATE_INTEGRATION_TEST
RUN_MYSQL_ORDER_FUNDS_INTEGRATION_TEST
RUN_MYSQL_ORDER_QUERY_INTEGRATION_TEST
RUN_MYSQL_ORDER_TIMEOUT_INTEGRATION_TEST
RUN_MYSQL_MESSAGE_RECEIPT_INTEGRATION_TEST
RUN_MYSQL_IDENTITY_INTEGRATION_TEST
RUN_MYSQL_MOCK_ORDER_FLOW_INTEGRATION_TEST
RUN_MYSQL_API_CLIENT_INTEGRATION_TEST
RUN_MYSQL_OPENAPI_SIGNATURE_INTEGRATION_TEST
RUN_MYSQL_API_CLIENT_IP_WHITELIST_INTEGRATION_TEST
RUN_MYSQL_OPENAPI_PRODUCT_INTEGRATION_TEST
RUN_MYSQL_OPENAPI_ORDER_CREATE_INTEGRATION_TEST
RUN_MYSQL_OPENAPI_ORDER_QUERY_INTEGRATION_TEST
RUN_MYSQL_OPENAPI_CANCEL_BALANCE_INTEGRATION_TEST
RUN_REDIS_OPENAPI_RATE_LIMIT_INTEGRATION_TEST
RUN_MYSQL_OPENAPI_REQUEST_LOG_INTEGRATION_TEST
RUN_MYSQL_RISK_RATE_LIMIT_INTEGRATION_TEST
RUN_REDIS_RISK_RATE_LIMIT_INTEGRATION_TEST
RUN_MYSQL_RISK_BLACKLIST_INTEGRATION_TEST
RUN_MYSQL_CAPACITY_BASELINE
RUN_REDIS_CAPACITY_BASELINE
P7_006_MYSQL_WRITE_WARMUP
P7_006_MYSQL_WRITE_OPERATIONS
P7_006_MYSQL_WRITE_CONCURRENCY
P7_006_MYSQL_READ_WARMUP
P7_006_MYSQL_READ_OPERATIONS
P7_006_MYSQL_READ_CONCURRENCY
P7_006_MYSQL_REPLAY_CONCURRENCY
P7_006_MYSQL_CANCEL_CONCURRENCY
P7_006_MYSQL_CONTENTION_REQUESTS
P7_006_MYSQL_CONTENTION_BALANCE
P7006_REDIS_OPERATIONS
P7006_REDIS_CONCURRENCY
APISTATION_PROVIDER_CREDENTIALS_ENABLED
APISTATION_PROVIDER_CREDENTIALS_PROVIDER_CODE
APISTATION_PROVIDER_CREDENTIALS_ACTIVE_SECRET_ENV
APISTATION_PROVIDER_CREDENTIALS_ACTIVE_SECRET_VERSION
APISTATION_PROVIDER_CREDENTIALS_PREVIOUS_SECRET_ENV
APISTATION_PROVIDER_CREDENTIALS_PREVIOUS_SECRET_VERSION
APISTATION_PROVIDER_SECRET_<NORMALIZED_PROVIDER_CODE>_<SLOT>
APISTATION_PROVIDER_FLOW_ENABLED
APISTATION_PROVIDER_FLOW_INITIAL_DELAY
APISTATION_PROVIDER_FLOW_FIXED_DELAY
APISTATION_PROVIDER_FLOW_BATCH_SIZE
APISTATION_PROVIDER_RELEASE_ENABLED
APISTATION_PROVIDER_RELEASE_INITIAL_DELAY
APISTATION_PROVIDER_RELEASE_FIXED_DELAY
APISTATION_PROVIDER_RELEASE_BATCH_SIZE
APISTATION_PROVIDER_LUBAN_ENABLED
APISTATION_PROVIDER_LUBAN_CONNECT_TIMEOUT
APISTATION_PROVIDER_LUBAN_REQUEST_TIMEOUT
APISTATION_PROVIDER_LUBAN_MAX_RESPONSE_BYTES
APISTATION_PROVIDER_LUBAN_CATALOG_MAX_PAGES
APISTATION_PROVIDER_LUBAN_ALLOCATION_TTL
APISTATION_PROVIDER_LUBAN_CURRENCY
APISTATION_PROVIDER_LUBAN_RETRY_AFTER
APISTATION_API_CLIENT_SECRET_PROTECTION_ENABLED
APISTATION_API_CLIENT_SECRET_PROTECTION_ACTIVE_ENCRYPTION_KEY
APISTATION_API_CLIENT_SECRET_PROTECTION_ACTIVE_KEY_VERSION
APISTATION_API_CLIENT_SECRET_PROTECTION_PREVIOUS_ENCRYPTION_KEY
APISTATION_API_CLIENT_SECRET_PROTECTION_PREVIOUS_KEY_VERSION
APISTATION_OPENAPI_SIGNATURE_ENABLED
APISTATION_OPENAPI_SIGNATURE_ALLOWED_CLOCK_SKEW
APISTATION_OPENAPI_SIGNATURE_NONCE_RETENTION
APISTATION_OPENAPI_SIGNATURE_MAX_BODY_BYTES
APISTATION_OPENAPI_SIGNATURE_CLEANUP_BATCH_SIZE
APISTATION_OPENAPI_SIGNATURE_CLEANUP_INITIAL_DELAY
APISTATION_OPENAPI_SIGNATURE_CLEANUP_FIXED_DELAY
APISTATION_OPENAPI_RATE_LIMIT_ENABLED
APISTATION_OPENAPI_REQUEST_LOG_ENABLED
APISTATION_RISK_RATE_LIMIT_ENABLED
APISTATION_ALERTING_ENABLED
APISTATION_ALERTING_INITIAL_DELAY
APISTATION_ALERTING_FIXED_DELAY
APISTATION_ALERT_PROVIDER_FAILURE_THRESHOLD
APISTATION_ALERT_PROVIDER_FAILURE_WINDOW
APISTATION_ALERT_PROVIDER_FAILURE_RECOVERY_WINDOW
APISTATION_ALERT_PROVIDER_FAILURE_COOLDOWN
APISTATION_ALERT_MYSQL_UNAVAILABLE_THRESHOLD
APISTATION_ALERT_MYSQL_UNAVAILABLE_WINDOW
APISTATION_ALERT_MYSQL_UNAVAILABLE_RECOVERY_WINDOW
APISTATION_ALERT_MYSQL_UNAVAILABLE_COOLDOWN
APISTATION_ALERT_REDIS_UNAVAILABLE_THRESHOLD
APISTATION_ALERT_REDIS_UNAVAILABLE_WINDOW
APISTATION_ALERT_REDIS_UNAVAILABLE_RECOVERY_WINDOW
APISTATION_ALERT_REDIS_UNAVAILABLE_COOLDOWN
APISTATION_ALERT_TRAFFIC_UNAVAILABLE_THRESHOLD
APISTATION_ALERT_TRAFFIC_UNAVAILABLE_WINDOW
APISTATION_ALERT_TRAFFIC_UNAVAILABLE_RECOVERY_WINDOW
APISTATION_ALERT_TRAFFIC_UNAVAILABLE_COOLDOWN
APISTATION_ALERT_ORDER_FUNDS_THRESHOLD
APISTATION_ALERT_ORDER_FUNDS_WINDOW
APISTATION_ALERT_ORDER_FUNDS_RECOVERY_WINDOW
APISTATION_ALERT_ORDER_FUNDS_COOLDOWN
APISTATION_ALERT_BATCH_JOB_FAILURE_THRESHOLD
APISTATION_ALERT_BATCH_JOB_FAILURE_WINDOW
APISTATION_ALERT_BATCH_JOB_FAILURE_RECOVERY_WINDOW
APISTATION_ALERT_BATCH_JOB_FAILURE_COOLDOWN
APISTATION_ALERT_TRAFFIC_REJECTION_THRESHOLD
APISTATION_ALERT_TRAFFIC_REJECTION_WINDOW
APISTATION_ALERT_TRAFFIC_REJECTION_RECOVERY_WINDOW
APISTATION_ALERT_TRAFFIC_REJECTION_COOLDOWN
LOG_STRUCTURED_FORMAT
APISTATION_PROVIDER_MOCK_MESSAGE_DELAY
APISTATION_PROVIDER_MOCK_MESSAGE_TEMPLATE
APISTATION_PROVIDER_MOCK_VERIFICATION_CODE
APISTATION_PROVIDER_MOCK_SCENARIO
APISTATION_PROVIDER_MOCK_RETRY_AFTER
APISTATION_PROVIDER_FLOW_ENABLED
APISTATION_PROVIDER_FLOW_INITIAL_DELAY
APISTATION_PROVIDER_FLOW_FIXED_DELAY
APISTATION_PROVIDER_FLOW_BATCH_SIZE
APISTATION_ORDER_TIMEOUT_ENABLED
APISTATION_ORDER_TIMEOUT_INITIAL_DELAY
APISTATION_ORDER_TIMEOUT_FIXED_DELAY
APISTATION_ORDER_TIMEOUT_BATCH_SIZE
APISTATION_ORDER_TIMEOUT_MAX_PER_RUN
APISTATION_MESSAGE_PROTECTION_ENABLED
APISTATION_MESSAGE_PROTECTION_ENCRYPTION_KEY
APISTATION_MESSAGE_PROTECTION_KEY_VERSION
APISTATION_MESSAGE_PROTECTION_PREVIOUS_ENCRYPTION_KEY
APISTATION_MESSAGE_PROTECTION_PREVIOUS_KEY_VERSION
APISTATION_IDENTITY_ENABLED
SESSION_TIMEOUT
SESSION_COOKIE_SECURE
```

本地开发数据库地址、用户名和密码必须分别通过 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD` 临时环境变量提供，不得把登录信息写入 YAML、SQL、README 或日志。生产环境必须使用权限受限的独立数据库账号。

订单超时调度默认启用，启动后 10 秒首次运行、之后每 30 秒运行一次，单页 50、单轮最多 500。可使用上述 `APISTATION_ORDER_TIMEOUT_*` 环境变量覆盖；test profile 会关闭自动调度，测试通过应用服务显式触发。`RUN_MYSQL_ORDER_TIMEOUT_INTEGRATION_TEST=true` 只用于显式真实 MySQL 门控。

短信持久化保护默认关闭。需要接收并持久化短信时，必须同时设置 `APISTATION_MESSAGE_PROTECTION_ENABLED=true` 和 `APISTATION_MESSAGE_PROTECTION_ENCRYPTION_KEY`；后者必须是 Base64 编码的 32 字节随机密钥材料，只能通过环境变量或密钥管理系统注入。缺少或非法密钥时接收能力不会以不安全方式降级，禁止把明文、测试占位值或数据库密码用作该密钥。`RUN_MYSQL_MESSAGE_RECEIPT_INTEGRATION_TEST=true` 只用于显式真实 MySQL 门控，测试使用独立的非生产测试密钥。

生产身份能力由 `APISTATION_IDENTITY_ENABLED` 控制，prod 默认开启、dev/test 默认关闭。身份服务复用经过安全校验的敏感文本保护契约，因此启用身份能力时必须同时正确启用上述消息保护并提供独立于数据库、Redis、API Client 和供应商秘密的保护密钥；缺失时应用失败关闭，不能降级为明文。`RUN_MYSQL_IDENTITY_INTEGRATION_TEST=true` 只允许用于随机、可销毁的隔离库，不得指向当前开发库或真实数据。

通用供应商流程调度在短信保护启用时才可能注册，dev 默认启动后 1 秒首次运行、之后每 1 秒扫描一次、每批最多 50 张未过期活动订单；可通过 `APISTATION_PROVIDER_FLOW_ENABLED`、`APISTATION_PROVIDER_FLOW_INITIAL_DELAY`、`APISTATION_PROVIDER_FLOW_FIXED_DELAY`、`APISTATION_PROVIDER_FLOW_BATCH_SIZE` 覆盖。test 固定关闭自动调度，prod 默认关闭并须在适配器、V3 映射和凭据全部验收后显式启用；生产不注册 Mock。

生产供应商凭据默认关闭。启用 P4-001 容器时，设置 `APISTATION_PROVIDER_CREDENTIALS_ENABLED=true`、供应商编码、活动秘密环境变量引用名和活动版本；轮换期间可同时设置上一秘密引用名和上一版本，完成切换后删除上一槽配置。引用指向的实际环境变量必须按 `APISTATION_PROVIDER_SECRET_<规范化供应商编码>_<槽位>` 命名，并只存在于启动应用的当前进程环境中；不要把实际值写入命令示例、YAML、数据库、日志或文档。供应商编码中的连字符在环境变量命名段中转换为下划线。

鲁班客户端也默认关闭。启用前同时设置 `APISTATION_PROVIDER_LUBAN_ENABLED=true`、供应商凭据编码 `LUBAN`，并由运营确认后显式提供 `APISTATION_PROVIDER_LUBAN_ALLOCATION_TTL` 和 `APISTATION_PROVIDER_LUBAN_CURRENCY`；传输超时、最大响应字节与受控重试提示可以按上述变量覆盖但会做安全范围校验。启用客户端只允许健康与管理员对账 Bean 装配，不等于授权购买；生产 `APISTATION_PROVIDER_FLOW_ENABLED` 和 `APISTATION_PROVIDER_RELEASE_ENABLED` 应保持关闭，直到 V11 隔离 MySQL、供应商参数及授权最小费用联调通过。释放任务一旦把不确定调用写为 `RELEASE_REQUESTING/RELEASE_OUTCOME_UNKNOWN/RELEASE_FAILED`，只进入人工对账，不会自动重复状态变更。

API 客户端 Secret 保护和开放 API 签名均默认关闭。生产启用签名时必须同时提供独立的活动 AES-256-GCM 主密钥和版本；轮换期间上一密钥/版本只能成对设置，且不得与活动槽或其他系统秘密相同。实际主密钥只能注入启动应用的当前进程环境或受控 KMS，不得写入命令示例、YAML、数据库、日志或文档。签名默认时间窗、nonce 保留和清理配置可以调整，但 nonce 保留不得短于两倍允许时钟偏差；非法资源或时间边界会使应用启动失败。

生产环境必须至少提供：

```text
DB_URL
DB_USERNAME
DB_PASSWORD
REDIS_HOST
```

## 常用命令

Windows PowerShell：

```powershell
$env:JAVA_HOME = 'D:\java1\JDK\JAVA21'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd spring-boot:run
```

自动化测试使用 H2，不需要连接本地 MySQL 和 Redis。正常运行开发环境前，需要先准备 MySQL 和 Redis，或通过以上环境变量指向可用服务。

阶段 1 注册、登录、会话、权限、密码、状态和管理员审计的完整覆盖范围见 [AUTH_TEST_MATRIX.md](./docs/testing/AUTH_TEST_MATRIX.md)。阶段 2 商品、钱包和订单的跨模块闭环、并发、幂等与回滚覆盖见 [P2_INTEGRATION_TEST_MATRIX.md](./docs/testing/P2_INTEGRATION_TEST_MATRIX.md)。阶段 3 Mock 申请、号码保护、事务边界、短信完成、故障恢复与资金一致性覆盖见 [P3_MOCK_FLOW_TEST_MATRIX.md](./docs/testing/P3_MOCK_FLOW_TEST_MATRIX.md)。P7-007 的认证/所有权、CSRF/签名/重放、敏感端点、备份可信边界及源码/配置/报告/构建产物扫描证据见 [安全检查清单](./docs/security/P7-007_SECURITY_CHECKLIST.md)。P7-008 的制品校验、health 晋级、灰度边界、Flyway 顺序和应用回滚见 [ops/deployment/README.md](./ops/deployment/README.md)。P7-009 的项目内上线验收结果语义、固定外部前置项和报告白名单见 [ops/release/README.md](./ops/release/README.md)。

需要重新验证真实 MySQL 空库迁移时，先创建空的 `api_station` 数据库，再使用当前终端的临时变量执行：

```powershell
$env:RUN_MYSQL_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=MySqlMigrationIntegrationTests test
```

该测试会修改指定数据库，只能指向可重建且没有业务数据的开发/测试库。

需要验证用户注册、密码哈希和默认角色在真实 MySQL 上的映射时执行：

```powershell
$env:RUN_MYSQL_REGISTRATION_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=UserRegistrationMySqlIntegrationTests test
```

该测试在事务中写入唯一测试用户并自动回滚，不保留测试用户或角色关联。

需要验证登录失败计数、会话用户映射、最后登录字段和登录审计在真实 MySQL 上的映射时执行：

```powershell
$env:RUN_MYSQL_LOGIN_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=UserLoginMySqlIntegrationTests test
```

该测试使用事务回滚，验证结束后不会保留测试用户、角色关联或登录日志。

需要验证密码哈希更新、用户状态转换以及 `sys_operation_log.detail_json` 在真实 MySQL 上的 JSON 映射时执行：

```powershell
$env:RUN_MYSQL_ACCOUNT_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=UserAccountManagementMySqlIntegrationTests test
```

该测试在事务中修改密码和状态、写入并查询成功审计后自动回滚，不保留测试用户、状态变化或审计记录。

需要验证国家/地区的 MySQL BIT、乐观锁、软删除和操作审计 JSON 映射时执行：

```powershell
$env:RUN_MYSQL_COUNTRY_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=CountryManagementMySqlIntegrationTests test
```

该测试在事务中完成国家创建、更新、停用、逻辑删除和 4 类成功审计校验后自动回滚，不保留测试用户、国家或审计记录。

需要验证服务项目的 MySQL 乐观锁、软删除和操作审计 JSON 映射时执行：

```powershell
$env:RUN_MYSQL_SERVICE_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=ServiceManagementMySqlIntegrationTests test
```

该测试在事务中完成服务创建、更新、停用、逻辑删除和 4 类成功审计校验后自动回滚，不保留测试用户、服务或审计记录。

需要验证 SKU 的 MySQL `DECIMAL(19,4)`、乐观锁、软删除和操作审计 JSON 映射时执行：

```powershell
$env:RUN_MYSQL_SKU_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=SkuManagementMySqlIntegrationTests test
```

该测试在事务中建立关联国家和服务，完成 SKU 创建、精确调价、停用、逻辑删除及 4 类成功审计校验后自动回滚，不保留测试用户、商品或审计记录。

需要验证钱包账户的 MySQL `DECIMAL(19,4)`、幂等开户、乐观锁、状态和操作审计 JSON 映射时执行：

```powershell
$env:RUN_MYSQL_WALLET_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=WalletAccountMySqlIntegrationTests test
```

该测试在事务中完成开户、重复开户、冻结和恢复，校验精确零余额、版本和 3 条 JSON 审计后自动回滚，不保留测试用户、钱包或审计记录。

需要验证资金流水的 MySQL `DECIMAL(19,4)`、用户行锁、五类记账、引用链、版本和幂等映射时执行：

```powershell
$env:RUN_MYSQL_WALLET_TRANSACTION_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=WalletTransactionMySqlIntegrationTests test
```

该测试在同一事务中完成充值、冻结、扣款、解冻、退款和幂等重放，校验账户版本、前后余额及引用关系后自动回滚，不保留测试用户、钱包、流水或审计记录。

需要验证模拟充值的 MySQL `DECIMAL(19,4)`、充值单版本、状态、幂等及充值单/账户/流水原子映射时执行：

```powershell
$env:RUN_MYSQL_WALLET_RECHARGE_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=WalletRechargeMySqlIntegrationTests test
```

该测试在同一事务中创建 TEST 充值单并完成幂等重放，校验四位小数、`PENDING → PAID` 版本、余额和 RECHARGE 流水后自动回滚，不保留测试用户、钱包、充值单、流水或审计记录。

需要验证订单创建的 MySQL `DECIMAL(19,4)`、商业快照、用户行锁、幂等、日限购和初始状态历史映射时执行：

```powershell
$env:RUN_MYSQL_ORDER_CREATE_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=OrderCreationMySqlIntegrationTests test
```

该测试在同一事务中建立用户、可售商品和已入账钱包，完成订单创建、幂等重放、冲突及日限购校验，并核对订单商业快照、状态历史、冻结流水和冻结后余额；事务结束后自动回滚，不保留测试数据。数据库凭据只能在当前进程通过环境变量注入。

需要验证订单资金的 MySQL 冻结、扣款、解冻、退款、引用链、幂等和并发事务映射时执行：

```powershell
$env:RUN_MYSQL_ORDER_FUNDS_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=OrderFundsMySqlIntegrationTests test
```

该测试在同一事务中完成订单冻结、全额扣款及幂等重放、扣款退款及幂等重放、第二订单解冻及幂等重放，核对可用/冻结余额和六条资金流水后自动回滚，不保留测试数据。数据库凭据只能在当前进程通过环境变量注入。

需要验证订单查询的 MySQL 所有权隔离、组合筛选、字面量关键词、稳定分页和只读边界时执行：

```powershell
$env:RUN_MYSQL_ORDER_QUERY_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=OrderQueryMySqlIntegrationTests test
```

该测试在外层事务中建立两名用户、商品、钱包和三张订单，验证本人详情隔离、管理员组合筛选、`%`/`_` 字面量匹配及 `createdAt DESC, id DESC` 稳定分页，并确认查询前后订单、历史和资金流水数量不变；事务结束后自动回滚。数据库凭据只能在当前进程通过环境变量注入。

需要验证订单取消的 MySQL 所有权、版本、状态历史、幂等解冻和事务映射时执行：

```powershell
$env:RUN_MYSQL_ORDER_CANCEL_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=OrderCancellationMySqlIntegrationTests test
```

该测试在外层事务中建立本人/他人用户、商品、钱包和冻结订单，验证他人取消按不存在处理、`CREATED → CANCELLED`、完整操作者/trace 历史、订单版本、冻结流水引用、精确一次解冻、重复取消不重复写入，以及取消后本人查询；事务结束后自动回滚。数据库凭据只能在当前进程通过环境变量注入。

需要验证订单状态历史的 MySQL 所有权隔离、字段白名单、审计字段、稳定正序分页和只读边界时执行：

```powershell
$env:RUN_MYSQL_ORDER_HISTORY_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=OrderStatusHistoryMySqlIntegrationTests test
```

该测试在外层事务中建立本人/他人用户、商品、钱包和一张已取消订单，验证他人历史按不存在处理、创建/取消时间线按 `createdAt ASC, id ASC` 稳定分页、网站原因白名单、ADMIN 操作者/trace/原始原因，以及查询前后订单、历史和资金流水数量不变；事务结束后自动回滚，不保留测试数据。数据库凭据只能在当前进程通过环境变量注入。

需要验证短信密文、V5/V10 映射、唯一键、验证码、完成历史和单次扣款在真实 MySQL 上的映射时执行：

```powershell
$env:RUN_MYSQL_MESSAGE_RECEIPT_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=MessageReceiptMySqlIntegrationTests test
```

该门控为自己创建随机且可清理的用户、商品、钱包、订单、供应商和号码数据，使用测试进程动态注入的独立测试密钥，验证相同短信重放只保存一条 `v2:` 正文/验证码密文及显式版本、追加一次完成时间线并扣款一次，同时确认 `uk_sms_message_dedup` 和 `uk_sms_message_provider_external` 存在；结束后按测试数据范围清理。数据库凭据只能在当前进程通过环境变量注入，消息测试密钥不得复用生产密钥。

需要验证 Mock 创建到短信完成的生产编排、号码真密文、V5 尝试/号码唯一键和失败资金恢复时执行：

```powershell
$env:RUN_MYSQL_MOCK_ORDER_FLOW_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -q -Dtest=MockOrderFlowMySqlIntegrationTests test
```

该门控通过生产订单创建服务完成冻结，再实际执行 Mock 申请、号码密文和 V10 版本持久化、事务外查询/拉取、短信密文去重和订单扣款，并另建无库存订单验证 `FAILED` 与精确解冻；测试动态生成独立非生产短信保护密钥，按 v2 AAD 实际解密号码以排除伪密文，校验 V5 唯一索引后按测试范围清理并断言无残留。数据库凭据只能注入当前 Maven 子进程，不得写入配置、命令输出或文档。

需要验证 V9 API 客户端 Secret 密文、轮换、状态、审计和事务回滚时执行：

```powershell
$env:RUN_MYSQL_API_CLIENT_INTEGRATION_TEST = 'true'
$env:DB_URL = '<当前 MySQL JDBC 地址>'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -q -Dtest=ApiClientManagementMySqlIntegrationTests test
```

该门控在测试进程内动态生成独立的 32 字节非生产主密钥，创建随机用户和客户端，验证 V9 三列、BCrypt、AES-GCM 实际解密、Secret 重置使旧值失效、禁用、版本和三条脱敏审计；外层事务结束后自动回滚。不要额外提供或复用生产主密钥，数据库凭据也只能注入当前 Maven 子进程。

需要验证开放 API 签名、V6 nonce 唯一键和真实 MySQL 并发防重放时执行：

```powershell
$env:RUN_MYSQL_OPENAPI_SIGNATURE_INTEGRATION_TEST = 'true'
$env:DB_URL = '<当前 MySQL JDBC 地址>'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -q -Dtest=OpenApiSignatureMySqlIntegrationTests test
```

该门控动态生成独立非生产 API 客户端主密钥，创建随机用户和客户端，验证 Flyway V9、V6 三列 nonce 唯一索引、8 路相同签名并发只有 1 个 200 且其余 7 个统一 401、持久化只含请求摘要，并在 `finally` 中显式删除 nonce、客户端、审计和用户测试数据。不要提供生产签名主密钥；数据库凭据只允许注入当前 Maven 子进程。

需要验证 API 客户端 IP 白名单 JSON、来源判定、nonce 顺序和并发版本时执行：

```powershell
$env:RUN_MYSQL_API_CLIENT_IP_WHITELIST_INTEGRATION_TEST = 'true'
$env:DB_URL = '<当前 MySQL JDBC 地址>'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -q -Dtest=ApiClientIpWhitelistMySqlIntegrationTests test
```

该门控在进程内动态生成独立非生产 API 客户端主密钥，验证 MySQL 原生 JSON/规范数组、白名单审计无地址明细、伪造转发头无效、拒绝来源不占 nonce、同一签名从允许来源成功，以及 8 路同版本修改只有一个成功；最后显式删除 nonce、客户端、审计和用户并断言零残留。不要提供生产主密钥；数据库凭据只允许注入当前 Maven 子进程。

需要验证开放商品的真实 MySQL 公开编码筛选、关联可售、金额精度、字段白名单和 nonce 时执行：

```powershell
$env:RUN_MYSQL_OPENAPI_PRODUCT_INTEGRATION_TEST = 'true'
$env:DB_URL = '<当前 MySQL JDBC 地址>'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -q -Dtest=OpenApiProductQueryMySqlIntegrationTests test
```

该门控在当前测试进程内动态生成独立非生产 API 客户端主密钥，创建随机客户端和 V2 国家/服务/可售及不可售 SKU，使用真实签名请求验证组合筛选、详情、`DECIMAL(19,4)` 四位精度、无内部 ID/供应商字段、商品版本零变化及 nonce 落库；最后显式删除 nonce、商品、客户端、审计和用户并断言零残留。不要提供生产主密钥；数据库凭据只允许注入当前 Maven 子进程。

需要验证开放下单在真实 MySQL 上的用户锁、跨客户端并发业务幂等、精确金额和资金一致性时执行：

```powershell
$env:RUN_MYSQL_OPENAPI_ORDER_CREATE_INTEGRATION_TEST = 'true'
$env:DB_URL = '<当前 MySQL JDBC 地址>'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -q -Dtest=OpenApiOrderCreationMySqlIntegrationTests test
```

该门控在当前测试进程内动态生成独立非生产 API 客户端主密钥，创建同属随机用户的两个客户端及 V2/V4 测试数据，用真实签名并发提交相同业务请求，验证 HTTP 201/200、V2/V4/V5 精确值、单订单/首条历史/冻结流水、下架后精确重放、同键不同 SKU 冲突、余额不足零副作用且不存在供应商尝试；最后显式删除 nonce、订单、流水、商品、客户端、审计和用户并断言零残留。不要提供生产主密钥；数据库凭据只允许注入当前 Maven 子进程。

需要验证开放订单详情、短信受控解密、V10 列映射、所有权和查询零业务写入时执行：

```powershell
$env:RUN_MYSQL_OPENAPI_ORDER_QUERY_INTEGRATION_TEST = 'true'
$env:DB_URL = '<当前 MySQL JDBC 地址>'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -q -Dtest=OpenApiOrderQueryMySqlIntegrationTests test
```

该门控在测试进程内动态生成彼此独立的非生产 API Client 主密钥及消息活动/上一密钥，创建随机用户、客户端、订单和活动/旧版本短信，用真实签名验证 Flyway V10 三列、本人订单详情、稳定分页、`v2:` 活动密钥和 V5 `v1:` 上一密钥真实解密、他人订单 404、响应字段白名单，以及查询前后订单/消息/钱包业务快照完全一致；最后显式删除 nonce、消息、订单、商品、客户端、审计和用户并断言零残留。不要提供或复用生产消息密钥，数据库凭据只能注入当前 Maven 子进程。

需要验证开放取消/余额在真实 MySQL 上的 V4/V5 锁、版本、并发单次解冻和取消/完成竞争时执行：

```powershell
$env:RUN_MYSQL_OPENAPI_CANCEL_BALANCE_INTEGRATION_TEST = 'true'
$env:DB_URL = '<当前 MySQL JDBC 地址>'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -q -Dtest=OpenApiCancellationBalanceMySqlIntegrationTests test
```

该门控在测试进程内动态生成独立非生产 API 客户端主密钥，创建随机本人/他人用户、两个同属本人客户端、钱包和多张冻结订单；用真实签名验证本人精确余额、缺失账户无副作用、他人取消 404、双客户端并发取消恰有一次首次结果和一次重放、单条历史/`UNFREEZE`、不可取消终态零副作用，以及取消与短信完成竞争只有一个冻结资金消费者。测试同时核对 V4/V5 相关索引、四位金额、版本和引用，最后显式删除 nonce、订单/日志/流水、钱包、商品、客户端和用户并断言零残留。数据库凭据只能注入当前 Maven 子进程，不得提供生产 Secret 或把数据库密码用作保护密钥。

需要验证真实 Redis 的 API Client 限流原子性、并发阈值、客户端隔离、TTL 和窗口恢复时执行：

```powershell
$env:RUN_REDIS_OPENAPI_RATE_LIMIT_INTEGRATION_TEST = 'true'
$env:REDIS_HOST = '127.0.0.1'
$env:REDIS_PORT = '6379'
$env:REDIS_DATABASE = '0'
.\mvnw.cmd -q -Dtest=OpenApiRateLimitRedisIntegrationTests test
```

该门控使用独立短窗口和随机客户端键，验证并发请求不会超过每客户端限额、不同客户端互不影响、TTL 存在且窗口后恢复；测试在 `finally` 中删除唯一键。Redis 进程必须先按本 README 的本地 Redis 说明启动，不能用进程内 Map 替代真实门禁。

需要验证真实 MySQL 的 V6 开放调用日志列/索引、唯一 trace、结果码、路径脱敏和敏感字段白名单时执行：

```powershell
$env:RUN_MYSQL_OPENAPI_REQUEST_LOG_INTEGRATION_TEST = 'true'
$env:DB_URL = '<当前 MySQL JDBC 地址>'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -q -Dtest=OpenApiRequestLogMySqlIntegrationTests test
```

该门控在进程内生成独立非生产 API Client 主密钥，使用真实签名验证成功、未匹配路径和重复请求关联 ID，检查稳定业务码、模板路径、规范请求摘要、无 Secret/签名/正文/响应/业务幂等键等敏感数据，并显式删除日志、nonce、客户端和用户后断言零残留。数据库凭据只能注入当前 Maven 子进程，不能把数据库密码用作任何保护密钥。

需要验证商品、钱包和订单完整生命周期在真实 MySQL 上的精确金额、幂等、版本、引用、查询零副作用和事务回滚时执行：

```powershell
$env:RUN_MYSQL_PRODUCT_WALLET_ORDER_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
.\mvnw.cmd -B -ntp -Dtest=ProductWalletOrderMySqlIntegrationTests test
```

该测试在外层事务中完成商品创建、开户、充值及重放、订单创建/冻结及重放、本人/ADMIN 查询与历史、取消/解冻及重放，核对 `DECIMAL(19,4)`、账户版本、订单状态、状态历史和充值/冻结/解冻流水；事务结束后自动回滚。数据库凭据只能在当前进程通过环境变量注入。

## 本地 Redis

当前开发机使用 Redis 8.6.2 standalone，监听 `127.0.0.1:6379`，仅用于本地开发且当前未配置密码。Cygwin 构建必须在安装目录下使用相对配置文件名启动：

```powershell
$redisDir = 'D:\Devleop\Redis\RedisMsys\Redis-8.6.2-Windows-x64-cygwin-with-Service'
Start-Process -FilePath "$redisDir\redis-server.exe" `
    -ArgumentList @('redis.conf') `
    -WorkingDirectory $redisDir `
    -WindowStyle Hidden

& "$redisDir\redis-cli.exe" -h 127.0.0.1 -p 6379 ping
```

预期返回 `PONG`。当前启动方式是普通后台进程，不是开机自启的 Windows 服务。

应用层 Redis 读写测试默认跳过，需要时执行：

```powershell
$env:RUN_REDIS_INTEGRATION_TEST = 'true'
$env:REDIS_HOST = '127.0.0.1'
$env:REDIS_PORT = '6379'
$env:REDIS_DATABASE = '0'
.\mvnw.cmd -B -ntp -Dtest=RedisConnectionIntegrationTests test
```

测试使用带过期时间的唯一键，并在结束时删除。生产环境不得直接使用当前无密码的本地配置，必须限制网络访问并按部署策略注入认证信息。

## 日志与健康检查

应用仅暴露 Actuator 的 `health`、`info` 和 `metrics` 端点。`health`/`info` 允许匿名访问：健康响应不返回组件列表、数据库或 Redis 详情，也不返回连接地址、凭据和异常信息；`info` 仅提供应用名称、描述、版本和 Java 版本等安全元数据。`metrics` 及具体指标路径只允许 `ADMIN`，`env`、线程转储、堆转储等端点未暴露且继续拒绝。Actuator 保留框架原生响应格式，不使用业务 `ApiResponse` 包装。

每个 HTTP 请求都会获得 `X-Request-Id`：符合 `[A-Za-z0-9._:-]` 且不超过 64 个字符的调用方标识会被沿用，否则生成 UUID；该标识会写回响应头并进入当前请求日志。开发环境控制台日志固定包含时间、级别、应用名、请求标识、线程、记录器和消息；生产环境默认通过 `LOG_STRUCTURED_FORMAT=logstash` 输出 Spring Boot 结构化 JSON，并自动携带 MDC 中的 `requestId`。只有日志采集平台明确支持其他 Boot 格式时才应覆盖该变量。请求完成日志只记录方法、无查询参数的路径、状态码和耗时，不记录请求体、认证头、密码、Token、完整号码或短信；未处理异常日志只记录稳定事件名和异常类型，不输出原始异常正文。

P7-003 在 Micrometer 中登记以下低基数业务指标；HTTP 请求、JVM 和 HikariCP 等运行数据继续使用框架内置指标：

| 指标 | 类型 | 受控标签 |
| --- | --- | --- |
| `apistation.order.creation` | Timer | `channel`、`outcome`、`reason` |
| `apistation.order.terminal` | Counter | `status`、`trigger` |
| `apistation.order.funds` | Counter | `operation`、`outcome` |
| `apistation.provider.call` | Timer | `provider`、`operation`、`outcome` |
| `apistation.order.number.allocation` | Timer | `provider`、`outcome` |
| `apistation.order.message.arrival` | Timer | `provider`、`outcome` |
| `apistation.risk.rejections`、`apistation.risk.unavailable` | Counter | `type` 或无业务标签 |
| `apistation.openapi.requests` | Timer | `outcome`、`code` |
| `apistation.jobs.items` | Counter | `job`、`outcome` |
| `apistation.alert.notifications` | Counter | `code`、`severity`、`transition` |
| `apistation.alert.active` | Gauge | `code`、`severity` |
| `apistation.alert.internal.failures` | Counter | `phase`、`code` |

所有自定义指标都会附加固定 `application` 标签。标签值只接受枚举或稳定代码，非法值归一为 `UNKNOWN`；用户/API Client/IP、requestId、订单号、交易号、号码、短信、Secret、签名、nonce、实际路径和原始异常不得作为标签。指标写入故障被隔离，不能改变下单、状态、资金、供应商或风控结果；指标也不替代订单历史、资金流水、V6 调用日志、V7 风险事件或操作审计。

P7-004 默认每 30 秒直接采样上述业务指标和 Boot 的 `db`/`redis` 健康贡献项，不解析日志文本。生产 profile 默认启用，dev/test 默认关闭；第一次读取累计业务指标只建立基线，避免把进程启动前的累计值当成新故障。告警策略如下：

| 告警码 | 信号与阈值 | 持续窗口 | 级别 | 恢复条件 | 冷却 |
| --- | --- | --- | --- | --- | --- |
| `PROVIDER_CONSECUTIVE_FAILURES` | `provider.call` 非成功调用累计 3 次；窗口内任一成功调用会清空候选 | 2 分钟 | `WARNING` | 至少一次成功调用后连续 2 分钟无失败 | 10 分钟 |
| `MYSQL_UNAVAILABLE` | `db` 健康贡献项连续 2 次非 `UP` | 1 分钟 | `CRITICAL` | 连续 1 分钟为 `UP` | 5 分钟 |
| `REDIS_UNAVAILABLE` | `redis` 健康贡献项连续 2 次非 `UP` | 1 分钟 | `CRITICAL` | 连续 1 分钟为 `UP` | 5 分钟 |
| `TRAFFIC_PROTECTION_UNAVAILABLE` | 风控不可用或已认证 OpenAPI 限流 503 增量达到 3 | 2 分钟 | `CRITICAL` | 连续 2 分钟无新增不可用 | 10 分钟 |
| `ORDER_FUNDS_ANOMALY` | `FAILED` 订单终态与失败资金操作合计达到 2 | 5 分钟 | `CRITICAL` | 连续 5 分钟无新增异常 | 15 分钟 |
| `BATCH_JOB_FAILURE` | 订单超时或 Mock 流程任务 `FAILED/ERROR` 达到 1 | 5 分钟 | `WARNING` | 连续 5 分钟无新增失败 | 15 分钟 |
| `TRAFFIC_REJECTION_SURGE` | 风控拒绝与 OpenAPI 基础限流 429 合计达到 100 | 5 分钟 | `WARNING` | 连续 5 分钟无新增拒绝 | 15 分钟 |

状态机只为一次活动故障发送一个 `TRIGGERED`，恢复时发送一个 `RECOVERED`；恢复后的再次触发还需通过冷却。并发调度使用非阻塞互斥，重叠采样直接跳过，不会重复触发或错误恢复。采样和通知异常只增加固定标签的内部失败指标，不传播到请求、订单、资金、供应商、风控或任务结果。

当前未绑定 webhook、邮件或监控厂商协议。默认 `AlertNotifier` 把触发/恢复写入专用 `apistation.alert.notifications` 计数器，并维护每个固定告警码的 `apistation.alert.active` 状态 Gauge，这些指标仍只允许 ADMIN 通过 Actuator 查看。部署方需要外部通知时应提供一个替代 `AlertNotifier` Bean；通知对象只含固定告警码、级别、触发/恢复状态、数值、阈值和受限时长，不能附加任意标签或原始异常正文。

需要同时验证真实 MySQL 和 Redis 的健康贡献项时，使用当前终端的临时环境变量执行：

```powershell
$env:RUN_DEPENDENCY_HEALTH_INTEGRATION_TEST = 'true'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/api_station?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = '<本机用户名>'
$env:DB_PASSWORD = '<本机密码>'
$env:REDIS_HOST = '127.0.0.1'
$env:REDIS_PORT = '6379'
$env:REDIS_DATABASE = '0'
.\mvnw.cmd -B -ntp '-Dtest=DependencyHealthIntegrationTests,AlertDependencyHealthIntegrationTests' test
```

这组测试只读取依赖健康状态，并验证生产告警采样器看到 MySQL/Redis 为健康，不应指向不可控环境；真实密码只在当前终端临时提供。

## 基础访问地址

开发环境启动后：

```text
健康检查：http://localhost:8080/actuator/health
应用信息：http://localhost:8080/actuator/info
运行指标：http://localhost:8080/actuator/metrics（需要 ADMIN）
OpenAPI JSON：http://localhost:8080/v3/api-docs
客户 OpenAPI JSON：http://localhost:8080/v3/api-docs/customer-v1
Swagger UI：http://localhost:8080/swagger-ui.html
```

Spring Security 已使用数据库用户、服务端会话、显式安全上下文持久化、CSRF、防会话固定攻击、路径角色规则和方法级授权，默认 Basic/Form 登录均已关闭。生产环境不包含框架默认账号或弱默认管理员。
