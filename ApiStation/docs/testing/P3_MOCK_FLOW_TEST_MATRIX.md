# P3 Mock 完整流程测试矩阵

本文记录 P3-007 对阶段 3 Mock 订单闭环的验收范围。所有场景都通过生产应用服务创建并冻结订单，再调用实际编排入口；不使用 SQL 夹具伪造 `ALLOCATING`、号码或短信完成状态。

## 生产闭环

```text
创建订单并冻结资金
  → 事务外 Mock 申请号码
  → 短事务保存供应商尝试、号码真密文和状态历史
  → 事务外查询申请并拉取短信
  → SmsMessageReceiver 保存短信密文并去重
  → OrderFunds 完成扣款
```

- `SmsOrderFlowService` 本身不启用数据库事务；申请、查询和拉取均在事务外执行。
- 数据库阶段由 `ProviderFlowTransaction` 和 `OrderProviderWorkflow` 使用独立短事务完成，沿用用户锁→订单锁→号码锁顺序并锁后重查。
- 号码和短信正文复用同一受控 `SensitiveTextProtector`，使用独立测试密钥生成 `v1:` AES-256-GCM 密文和 HMAC-SHA-256 摘要；测试会实际解密号码以排除明文、Base64 伪密文和占位值。
- 消息保存、去重、完成历史和扣款全部复用 P3-006 `SmsMessageReceiver`，不在编排层复制逻辑。

## H2 自动化场景

| 场景 | 关键断言 |
| --- | --- |
| 成功闭环与重复执行 | `CREATED → ALLOCATING → NUMBER_ALLOCATED → WAITING_MESSAGE → MESSAGE_RECEIVED → COMPLETED`；一条尝试、一条号码、一条消息、一次扣款；重放不增加任何记录 |
| 8 路并发执行 | 多线程竞争后仍只有一个供应商申请、号码、消息和扣款；订单状态与余额一致 |
| 无库存 | 订单进入 `FAILED`，追加失败历史并精确解冻；不保存号码、消息或扣款 |
| 申请临时异常 | 首次保留可恢复的 `ALLOCATING` 和冻结资金；恢复后用同一稳定申请键完成，不重复申请或扣款 |
| 查询超时与短信拉取超时 | 已分配订单保持 `WAITING_MESSAGE` 和冻结资金；恢复后继续查询/拉取并完成 |
| 申请结果未知对账 | 首次记录待对账；再次执行以同一幂等键恢复外部申请引用，再查询和拉取，不创建第二个资源 |
| 取消与订单到期 | `CREATED`、`ALLOCATING`、`NUMBER_ALLOCATED`、`WAITING_MESSAGE` 均可进入本地 `CANCELLED`/`EXPIRED` 终态并精确解冻，重复执行不重复释放资金 |
| 事务边界 | 包装后的 `SmsProvider` 在每次申请、查询、拉取调用时断言当前没有活动数据库事务 |

Mock 是仅用于 `dev`/`test` 的单进程资源。取消或超时后，本地订单立即终止、调度不再拉取、资金在同一短事务恢复；Mock 申请携带 20 分钟截止时间但不会后台主动释放，V5 号码也仍保留分配时状态。该边界已登记为 `DEBT-019`；真实供应商的上游取消/释放与结果未知对账属于阶段 4，不能在 P3-007 中提前实现。

## 真实 MySQL 门禁

`MockOrderFlowMySqlIntegrationTests` 由 `RUN_MYSQL_MOCK_ORDER_FLOW_INTEGRATION_TEST=true` 显式开启，并使用当前测试进程动态生成的独立非生产短信保护密钥。门禁覆盖：

- Flyway V1-V8 现有 `sms_order_provider_attempt`、`sms_number`、`sms_message` 映射和唯一键；
- 真实 `DATETIME(3)`、`DECIMAL(19,4)`、JPA/JDBC 悲观锁与唯一键行为；
- 成功闭环及重放、可解密的号码真密文、短信密文、完整状态历史和单次扣款；
- 无库存失败、单次解冻、无号码/短信/扣款残留；
- 测试创建的数据按唯一范围清理，结束后显式断言无残留。

2026-08-02 验收结果：H2 场景 7/7、真实 MySQL 8.0.44 门禁 1/1 通过；Java 21 完整 `verify` 共 284 项，263 通过、21 个外部依赖门禁默认跳过、失败 0、错误 0，并生成 `target/ApiStation.jar`。
