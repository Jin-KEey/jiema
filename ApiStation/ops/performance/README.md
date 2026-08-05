# P7-006 本地容量基线

本目录提供可重复的本地性能与并发门禁，结果只代表执行报告中记录的本机环境，不代表生产容量承诺。

## 安全边界

- MySQL 门禁只创建名称匹配 `apistation_p7006_<12 位十六进制>` 的随机数据库，确认目标原先不存在后才迁移和写入，并在应用连接池关闭后删除该数据库。
- Redis 门禁只使用随机规则、客户端和主体生成的 P7-006 测试键；执行前清理同批键，执行后在 `finally` 中删除并断言不存在。
- 不得把开发库、生产库或共享数据库作为恢复或压测目标。MySQL 账号必须仅通过当前进程的 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD` 注入。
- 报告只含场景、聚合延迟/吞吐/错误类型、测试 JVM 进程 CPU/归一化 CPU、峰值堆、运行时版本和布尔不变量；不含数据库名、账号、密码、业务 ID、请求 ID 或异常正文。独立 MySQL/Redis 服务端资源不在该 JVM 采样范围内。
- 报告写入 `target/performance/`，是本地验证产物，不应长期无边界保留。

## 执行

使用 Java 21，在项目根目录按依赖选择门禁：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File `
    .\ops\performance\Invoke-P7-006CapacityBaseline.ps1 -RunMySql -RunRedis
```

也可以只运行 `-RunMySql` 或 `-RunRedis`。MySQL 门禁要求当前进程已设置三个 `DB_*` 环境变量；Redis 连接沿用测试配置支持的 `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD` 和 `REDIS_DATABASE` 环境变量。

默认负载包括：真实 HTTP 订单写入/读取及资金竞争、OpenAPI Redis 热键和客户端隔离、风控 Redis 热键和主体隔离。Redis 操作数和并发可在安全范围内通过 `P7006_REDIS_OPERATIONS`、`P7006_REDIS_CONCURRENCY` 调整；MySQL 场景的允许参数见测试类边界校验。

成功时生成：

- `p7-006-mysql-http.json`
- `p7-006-redis-openapi.json`
- `p7-006-redis-risk.json`

任何阈值、原子计数、余额守恒、幂等、唯一终态、限流隔离或清理断言失败都会使 Maven 门禁失败；失败前遗留的同名报告会在下次执行开始时删除，避免把旧报告误认为本次证据。
