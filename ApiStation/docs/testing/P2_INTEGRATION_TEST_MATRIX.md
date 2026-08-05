# 阶段 2 商品、钱包和订单集成测试矩阵

本文记录 `P2-012` 对 P2-001 至 P2-011 纵向切片的跨模块验收范围。单模块的参数、状态机和仓储细节仍由各自单元测试与集成测试负责；本矩阵重点验证真实业务链中的模块协作、不变量和失败边界。

## 1. 跨模块 H2 验收

测试类：`ProductWalletOrderIntegrationTests`

| 用例 | 覆盖流程 | 核心断言 |
| --- | --- | --- |
| 网站完整生命周期 | 可售商品 → 开户 → TEST 充值 → 创建/冻结 → 本人/ADMIN 查询与历史 → 本人取消/解冻 | 开户、充值、订单和取消重放均幂等；他人订单按不存在处理；普通用户不能访问 ADMIN；网站/ADMIN 字段白名单不同；GET 前后订单、历史、流水和余额不变；最终只有一条充值、一条冻结和一条解冻 |
| 稳定分页 | 同创建时间的两张订单；同创建时间的创建/取消历史 | 订单固定 `createdAt DESC, id DESC`；历史固定 `createdAt ASC, id ASC`；跨页无重复或遗漏；查询零副作用 |
| 并发余额竞争 | 充值 5 元后，两张不同订单并发冻结各 4 元 | 仅一张订单成功；另一张稳定返回余额不足；余额保持可用 1、冻结 4，不出现负数；只有一条订单历史和一条冻结流水 |
| 故障原子回滚 | 先完成真实充值，再令订单历史存储失败 | 订单、首条历史和冻结整体失败；已完成的充值单、充值流水和账户余额保持不变 |

H2 订单测试脚本补充了与 V4 等价的最小 `wallet_recharge_order` 表，仅供测试组合使用；没有修改生产 Flyway V4/V5。

## 2. 真实 MySQL 门控

测试类：`ProductWalletOrderMySqlIntegrationTests`

显式开关：

```text
RUN_MYSQL_PRODUCT_WALLET_ORDER_INTEGRATION_TEST=true
```

该门控在 MySQL 8.0.44、Flyway V8 上通过应用服务完成商品、钱包和订单完整生命周期，验证：

- `DECIMAL(19,4)` 充值、冻结和解冻金额；
- 充值、订单创建和取消幂等重放；
- 本人隔离与 ADMIN 审计视图；
- 订单倒序分页、历史正序时间线和 GET 零副作用；
- 订单、历史、钱包版本及充值/冻结/解冻流水一致；
- 外层事务结束后自动回滚，不保留测试业务数据。

数据库地址、用户名和密码只能由当前进程的 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD` 环境变量注入。

## 3. 既有真实 MySQL 门控

P2-012 完整验收同时启用以下既有门控，防止跨模块测试掩盖纵向切片回归：

- `RUN_MYSQL_WALLET_RECHARGE_INTEGRATION_TEST`
- `RUN_MYSQL_ORDER_CREATE_INTEGRATION_TEST`
- `RUN_MYSQL_ORDER_FUNDS_INTEGRATION_TEST`
- `RUN_MYSQL_ORDER_QUERY_INTEGRATION_TEST`
- `RUN_MYSQL_ORDER_CANCEL_INTEGRATION_TEST`
- `RUN_MYSQL_ORDER_HISTORY_INTEGRATION_TEST`
- `RUN_MYSQL_PRODUCT_WALLET_ORDER_INTEGRATION_TEST`

2026-08-01 完整 `verify` 共 222 项：211 通过、11 个其他真实依赖门控跳过、失败 0、错误 0，并生成 `target/ApiStation.jar`。

## 4. 延后边界

- P2-012 没有新增生产 API、业务状态或数据库迁移。
- `%keyword%` 跨列查询的 `DEBT-018` 继续保留；只有真实数据量、慢查询或执行计划证明需要时才新增索引迁移。
- 当前并发测试验证单实例数据库锁和资金不变量；更高并发、多实例锁等待与容量上限留给 `P7-006`。
- 分配号码、短信、完成订单、超时解冻/退款的端到端闭环由 P3-001 至 P3-007 继续实现和验收。
