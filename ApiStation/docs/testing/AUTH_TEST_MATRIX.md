# 阶段 1 认证与权限测试矩阵

本文件记录 P1-002 至 P1-007 已完成的自动化测试边界。继续开发认证或权限功能时，先查本矩阵，只补真实缺口，不重复已有场景。

## 当前验证结果

| 验证层级 | 数量 | 最近结果 |
| --- | ---: | --- |
| H2 认证与权限测试 | 40 | 40/40 通过 |
| 真实 MySQL 事务回滚测试 | 3 | 3/3 通过，测试用户、登录日志和操作审计残留均为 0 |
| 项目完整构建 | 69 | 失败 0、错误 0、跳过 6 个需显式开启的真实依赖测试 |

## 功能覆盖

| 功能 | 主要测试类 | 已覆盖边界 |
| --- | --- | --- |
| 用户注册 | `UserRegistrationIntegrationTests`、`UserRegistrationServiceTests`、`UserRegistrationMySqlIntegrationTests` | 匿名注册、字段校验、用户名规范化、重复用户名、数据库唯一约束竞争、密码哈希、默认 USER 角色、CSRF 精确豁免、真实 MySQL 映射与回滚 |
| 登录、锁定与退出 | `UserSessionIntegrationTests`、`UserLoginMySqlIntegrationTests` | 登录会话、当前用户、错误密码与未知用户同响应、第五次失败锁定、禁用登录、过期锁恢复、CSRF 退出、登录审计、真实 MySQL 最后登录字段与回滚 |
| 路径和方法授权 | `SecurityAuthorizationIntegrationTests` | 匿名 401、普通用户与管理员隔离、数据库角色装载、既有会话角色授予与撤销即时刷新、方法级 ADMIN、开放 API 拒绝、未知路径失败关闭、数据库 UserDetailsService |
| 会话状态复核 | `UserSessionIntegrationTests`、`UserAccountManagementIntegrationTests` | 账号禁用、有效锁定或逻辑删除后旧会话失效；过期临时锁在既有会话请求时恢复；角色变化不要求重新登录 |
| 密码和用户状态 | `UserAccountManagementIntegrationTests`、`UserStatusServiceTests`、`UserAccountManagementMySqlIntegrationTests` | CSRF、当前密码错误、强度、密码复用、修改后当前会话失效、管理员状态权限、自身保护、重复状态、禁止人工 LOCKED、目标不存在、乐观锁冲突、真实 MySQL 映射与回滚 |
| 管理员操作审计 | `OperationAuditIntegrationTests`、`UserAccountManagementMySqlIntegrationTests` | 成功/失败审计、目标不存在、成功事务回滚、失败审计尽力写入、越权、分页筛选、详情白名单、敏感原因脱敏、真实 MySQL JSON 映射与回滚 |
| 跨模块当前密码重新认证 | `ApiClientManagementIntegrationTests`、`ApiClientRequestSensitiveDataTests` | `auth.api.CurrentPasswordVerifier` 窄契约；API Client 创建、Secret 重置、停用和 IP 白名单修改在写入前校验当前密码；缺失/错误密码零副作用，write-only 字段和 `toString()` 不泄露密码 |

## 已确认但尚未实现的边界

- V8 的 `permission_code` 尚未装载为 Spring Security Authority；当前运行时授权边界为 `USER`/`ADMIN` 角色。等首个确需细粒度权限的后台功能出现时，再设计权限码装载和接口权限表达。
- 修改密码只立即注销当前会话，其他设备会话尚未统一撤销；需要单独设计用户安全版本或全局会话索引。
- 公开注册尚未加入限流、验证码、邮箱验证和反自动化措施，公网部署前必须完成。
- 操作审计目前只显式覆盖管理员用户状态变更，后续高风险后台用例需要逐项接入。

## 常用验证命令

PowerShell 中包含多个测试类的 `-Dtest` 参数必须整体使用单引号：

```powershell
.\mvnw.cmd -B -ntp '-Dtest=OperationAuditIntegrationTests,SecurityAuthorizationIntegrationTests,UserAccountManagementIntegrationTests,UserRegistrationIntegrationTests,UserRegistrationServiceTests,UserSessionIntegrationTests,UserStatusServiceTests' test
.\mvnw.cmd -B -ntp clean verify
```

真实 MySQL 测试必须显式设置对应 `RUN_MYSQL_*_INTEGRATION_TEST=true` 和临时数据库环境变量；测试使用事务回滚，不得把密码写入本文件或项目配置。
