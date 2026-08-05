# ApiStation 项目工作区

本目录包含 ApiStation 后端、网站前端、项目级规划与开发协作文档。实现事实以实际代码、Flyway 迁移和测试结果为准；当前任务、阻塞项和最近验证只以 [开发日志](./开发日志.md) 第 1 节为准。

## 快速入口

- [当前执行工作流](./NEW-WORKFLOW.md)
- [当前开发日志](./开发日志.md)
- [项目文档索引](./docs/README.md)
- [服务器部署指南](./docs/deployment/服务器部署指南.md)
- [后端工程](./ApiStation/README.md)
- [前端工程](./ApiStationWeb/README.md)

## 目录结构

```text
Api/
├─ ApiStation/             Java 21 / Spring Boot 后端
│  ├─ docs/                后端 OpenAPI、安全与测试矩阵
│  └─ ops/                 数据库、部署、性能、发布与安全运维
├─ ApiStationWeb/          Vue 3 / TypeScript 网站前端
├─ docs/
│  ├─ deployment/          服务器部署、配置、验收与回滚指南
│  ├─ planning/            产品总体规划与前端规划
│  ├─ quality/             Bug、安全和流程问题登记
│  ├─ workflows/           专项检查工作流
│  ├─ logs/archive/        历史开发日志
│  └─ archive/workflows/   已停用工作流
├─ NEW-WORKFLOW.md         当前开发执行入口
└─ 开发日志.md             当前进度唯一事实源
```

根目录的本地凭据文件不是项目文档，不得复制到文档目录、构建制品、日志或回复中。
