# Flyway 数据库迁移目录

所有数据库结构变化都必须通过新的 Flyway SQL 文件完成。

当前迁移：

```text
V1__create_auth_tables.sql
V2__create_product_tables.sql
V3__create_provider_tables.sql
V4__create_wallet_tables.sql
V5__create_sms_tables.sql
V6__create_openapi_tables.sql
V7__create_risk_tables.sql
V8__seed_roles_and_permissions.sql
```

V1-V8 已于 2026-07-30 在 MySQL 8.0.44 空库验证通过。迁移共创建 27 张业务表，并写入 2 个角色、15 个权限和 20 条角色权限关系。

已经在共享环境执行过的迁移文件不得直接修改，应新增更高版本的迁移进行修正。迁移脚本不负责 `CREATE DATABASE` 或 `USE`，目标数据库由 JDBC 连接配置选择。
