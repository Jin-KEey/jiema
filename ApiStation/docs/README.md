# ApiStation 后端文档索引

本目录只维护后端专项文档；安装、配置、运行和公开入口见 [后端 README](../README.md)，稳定模块边界和事务约束见 [ARCHITECTURE](../ARCHITECTURE.md)。

## OpenAPI

- [客户 OpenAPI 使用说明](./openapi/README.md)
- [客户 OpenAPI 回归矩阵](./openapi/REGRESSION_MATRIX.md)

## 测试矩阵

- [认证与授权测试矩阵](./testing/AUTH_TEST_MATRIX.md)
- [阶段 2 跨模块集成测试矩阵](./testing/P2_INTEGRATION_TEST_MATRIX.md)
- [阶段 3 Mock 流程测试矩阵](./testing/P3_MOCK_FLOW_TEST_MATRIX.md)

## 安全

- [P7-007 安全检查清单](./security/P7-007_SECURITY_CHECKLIST.md)

数据库、部署、性能、发布和安全运维说明位于 [ops](../ops/)；Flyway 迁移说明保留在迁移目录，避免与实际迁移文件分离。
