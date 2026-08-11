# 客户开放 API 回归矩阵

本矩阵是 P6-010 的稳定测试入口。当前验证总数和最近一次外部门禁结果只记录在根目录 `开发日志.md` 第 1 节；这里维护“风险 → 自动化证据”的映射，不复制每轮数字。

## 常规回归

| 风险 | 主要自动化证据 |
| --- | --- |
| Client Secret 一次展示、加密、轮换、禁用、所有权、审计及四类客户端写操作当前密码重新认证 | `ApiClientManagementIntegrationTests`、`ApiClientRequestSensitiveDataTests`、`ApiClientSecretProtectionTests` |
| 签名规范、五头单值、非法头、时间窗、跨客户端隔离和 nonce 顺序/并发防重放 | `OpenApiRequestCanonicalizerTests`、`OpenApiSignatureIntegrationTests` |
| IP/CIDR 规范化、远端地址信任边界和拒绝来源不占 nonce | `ApiClientIpWhitelistTests`、`OpenApiSignatureIntegrationTests` |
| 商品公开字段、组合筛选、稳定分页、不可售隐藏和零副作用 | `OpenApiProductQueryIntegrationTests` |
| 下单签名、用户级业务幂等、跨客户端/并发重放、错误码和单次冻结 | `OpenApiOrderCreationIntegrationTests` |
| 本人订单、跨用户隔离、严格 20 分钟/自然有效期边界、短信稳定分页、密钥版本和事务外解密 | `OpenApiOrderQueryIntegrationTests` |
| 取消资源幂等、全状态矩阵、余额、取消/完成竞争和单次资金消费 | `OpenApiCancellationBalanceIntegrationTests` |
| 认证后限流、429 消费 nonce、503 失败关闭、调用日志脱敏和故障隔离 | `OpenApiTrafficControlIntegrationTests` |
| 验签后的 400/405/415 统一错误码和 nonce 消费 | `OpenApiSignatureIntegrationTests` |
| 8 个客户操作、五头安全要求、公开 schema、错误/限流响应头和禁用文档 | `OpenApiDocumentationIntegrationTests`、`OpenApiDocumentationDisabledIntegrationTests` |
| Java 示例查询规范化、GET/POST HMAC 及 Secret 离线边界 | `OpenApiExampleContractTests` |
| 模块公开 API/internal 依赖方向 | `ModuleArchitectureTests` |

在 Java 21 下执行当前开放 API 常规矩阵：

```powershell
.\mvnw.cmd -q '-Dtest=ApiClientManagementIntegrationTests,OpenApiSignatureIntegrationTests,OpenApiProductQueryIntegrationTests,OpenApiOrderCreationIntegrationTests,OpenApiOrderQueryIntegrationTests,OpenApiCancellationBalanceIntegrationTests,OpenApiTrafficControlIntegrationTests,OpenApiDocumentationIntegrationTests,OpenApiDocumentationDisabledIntegrationTests,OpenApiExampleContractTests,ModuleArchitectureTests' test
```

## 真实依赖门禁

真实门禁必须连接可控测试/开发实例，凭据只注入当前 Maven 子进程，测试 Secret/消息密钥由测试进程独立随机生成。每个门禁都必须清理自己的数据或键。

| 真实边界 | 门禁测试 | 显式开关 |
| --- | --- | --- |
| V9 Client Secret 生命周期 | `ApiClientManagementMySqlIntegrationTests` | `RUN_MYSQL_API_CLIENT_INTEGRATION_TEST` |
| V6 nonce 唯一键并发防重放 | `OpenApiSignatureMySqlIntegrationTests` | `RUN_MYSQL_OPENAPI_SIGNATURE_INTEGRATION_TEST` |
| MySQL JSON 白名单及并发版本 | `ApiClientIpWhitelistMySqlIntegrationTests` | `RUN_MYSQL_API_CLIENT_IP_WHITELIST_INTEGRATION_TEST` |
| 商品金额/公开字段/零写入 | `OpenApiProductQueryMySqlIntegrationTests` | `RUN_MYSQL_OPENAPI_PRODUCT_INTEGRATION_TEST` |
| 跨客户端业务幂等和单次冻结 | `OpenApiOrderCreationMySqlIntegrationTests` | `RUN_MYSQL_OPENAPI_ORDER_CREATE_INTEGRATION_TEST` |
| V10 消息版本、所有权和只读查询 | `OpenApiOrderQueryMySqlIntegrationTests` | `RUN_MYSQL_OPENAPI_ORDER_QUERY_INTEGRATION_TEST` |
| 取消/完成竞争和冻结资金一致性 | `OpenApiCancellationBalanceMySqlIntegrationTests` | `RUN_MYSQL_OPENAPI_CANCEL_BALANCE_INTEGRATION_TEST` |
| V6 脱敏调用日志和唯一 trace | `OpenApiRequestLogMySqlIntegrationTests` | `RUN_MYSQL_OPENAPI_REQUEST_LOG_INTEGRATION_TEST` |
| Redis Lua 原子限流、隔离、TTL 和恢复 | `OpenApiRateLimitRedisIntegrationTests` | `RUN_REDIS_OPENAPI_RATE_LIMIT_INTEGRATION_TEST` |

门禁开关只用于测试选择，不能启用生产能力。数据库密码不得用作 API Client、消息或供应商保护密钥，也不得写入命令、配置、文档或测试报告。

## 失败判定

以下任一情况都应阻止 P6-010 或后续开放 API 变更完成：

- 相同客户端相同 nonce 在顺序或并发场景接受超过一次。
- 同一用户相同业务幂等键生成多个订单、状态历史或冻结流水。
- 他人订单、短信、余额或客户端可被读取/修改，或错误响应泄露资源是否存在。
- 已到 20 分钟或自然有效期边界的客户订单/短信仍可读取，或过期检查后仍继续解密消息。
- 429 未消费 nonce、Redis 故障绕过限流，或日志故障回滚业务事实。
- 响应/OpenAPI 暴露内部 ID、版本、Secret、密文、摘要、号码或供应商字段。
- 真实门禁结束后残留测试数据/Redis 键，或任何保护密钥复用数据库密码。
