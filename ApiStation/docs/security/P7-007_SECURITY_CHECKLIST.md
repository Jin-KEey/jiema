# P7-007 安全测试与敏感数据检查清单

本清单记录可重复的“风险 → 证据”映射。测试数量和最近一次完整结果只以项目根目录 `开发日志.md` 第 1 节为准；攻击值全部为合成值，不得把真实凭据、备份内容或业务敏感正文写入测试、报告或输出。

| 检查域 | 结论与主要证据 |
| --- | --- |
| 未认证、低权限、未知路径 | `SecurityAuthorizationIntegrationTests` 验证匿名 401、USER/ADMIN 隔离、方法授权、未知路径失败关闭、网站会话不能代替 OpenAPI 签名；`ActuatorEndpointTests`/`OperationalMetricsIntegrationTests` 验证 health/info/metrics 权限和 env 未暴露。 |
| 跨用户与对象所有权 | API Client、订单、短信、余额和操作审计的现有集成测试把所有权下推到查询/写入条件；不存在与他人资源保持相同安全错误外观。 |
| CSRF 与高风险重新认证 | 网站写入口继续要求 CSRF；`ApiClientManagementIntegrationTests` 额外验证客户端创建、Secret 重置、停用和 IP 白名单修改必须提供正确当前密码，错误密码不生成凭据、不改版本且不新增失败写入。 |
| 签名、规范化与重放 | `OpenApiSignatureIntegrationTests`、`OpenApiRequestCanonicalizerTests` 及订单/OpenAPI 相邻套件覆盖五头单值、正文/路径/查询规范化、时间窗、恒定时间验签、nonce 顺序与并发防重放、认证前拒绝不消耗 nonce。 |
| 来源地址与转发头 | 现阶段只信任 Servlet `remoteAddr`；OpenAPI 商品/订单测试证明伪造 `X-Forwarded-For` 不会绕过白名单。受信代理网段和转发链继续登记为 `DEBT-026`，部署拓扑确定前不猜测代理协议。 |
| 输入、错误与故障关闭 | MVC 校验、统一异常、OpenAPI 400/401/403/404/405/409/413/415/429/503、风控 403/429/503 和依赖故障测试均验证稳定错误码、`no-store` 及不返回原始异常。 |
| 密码、Secret、消息与对象字符串 | 当前密码只进入 write-only 请求字段和认证窄契约，不进入应用命令/审计；四类请求 `toString()` 固定脱敏。既有 API Secret、消息/号码密文、供应商凭据和告警白名单测试继续验证密钥独立、密文存储及字符串脱敏。 |
| 备份可信与恢复边界 | `ApiStation.DatabaseBackup.Tests.ps1` 验证 v2 HMAC-SHA256 清单、同步伪造拒绝、同一已校验 SQL 句柄、防重解析点、完整到期清理和缺字段保留；隔离 MySQL 门禁验证非表对象拒绝及完整恢复。 |
| 源码、配置和构建证据 | `Invoke-ApiStationSensitiveDataScan.ps1` 只输出规则与相对位置，不输出匹配正文；扫描生产源码/配置、`ops` 运维脚本、`target/classes`，最终阶段再扫描 JAR、Surefire 报告、性能报告和日志。`SensitiveDataScanContractTests` 证明硬编码配置会失败、环境变量占位可通过。 |
| 模块与事实边界 | `ModuleArchitectureTests` 保证公开 API/internal 方向；安全扫描、指标、告警、调用日志、风险事件、操作审计、订单历史、资金流水和备份清单仍是独立事实，不互相解析或复制。 |

## 可重复命令

```powershell
$env:JAVA_HOME = 'D:\java1\JDK\JAVA21'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

.\mvnw.cmd -q '-Dtest=ApiClientManagementIntegrationTests,ApiClientRequestSensitiveDataTests,SecurityAuthorizationIntegrationTests,UserAccountManagementIntegrationTests,OpenApiSignatureIntegrationTests,OpenApiOrderCreationIntegrationTests,OpenApiTrafficControlIntegrationTests,ActuatorEndpointTests,OperationalMetricsIntegrationTests,CommonWebContractTests,DatabaseBackupSafetyContractTests,SensitiveDataScanContractTests,ModuleArchitectureTests' test
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File .\ops\security\Invoke-ApiStationSensitiveDataScan.ps1
```

真实备份恢复门禁默认跳过，必须按 `ops/database/README.md` 只对随机隔离库执行。外部供应商、受信代理拓扑、生产 KMS/介质不可变性、部署回滚和生产渗透目标不在 P7-007 授权范围内。
