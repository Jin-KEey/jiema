# ApiStation 上线验收门禁

本目录把 P7-009 的项目内核心验收固化为可重复、失败关闭的门禁。它只读取源码、生产配置、Flyway 文件、运维入口、最终 JAR 和 Surefire 报告，并调用既有敏感数据扫描器；不会连接数据库、Redis、供应商或公网，不会启动/停止服务，也不会执行发布、恢复、迁移、流量切换或回滚。

## 两层结论

- `softwareReleaseCandidate=ACCEPTED` 表示当前项目内的功能/权限/资金测试入口、Java 21 构建契约、生产外部配置边界、健康/指标/告警配置、Flyway V1-V16、备份恢复、性能、安全和部署回滚证据齐全，且 Final 模式下最终 JAR、Maven 报告和敏感数据扫描通过。
- `productionCutover=NOT_AUTHORIZED` 是固定安全边界。门禁不把本机验证冒充生产审批；HTTPS/受信代理、生产 Secret 管理、最小权限数据库账号、会话与路由拓扑、集中告警/日志、制品证明/不可变存储及真实供应商首次配置仍需在明确平台和获授权环境中逐项关闭。

因此，项目内验收通过不授权操作当前开发库、真实数据、生产服务或公网目标，也不表示已完成生产容量评估或真实供应商验收。

## 使用方式

开发期只验证源码和门禁结构：

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass `
  -File .\ops\release\Invoke-ApiStationReleaseAcceptance.ps1 `
  -Mode Source
```

完整 `mvnw.cmd -q verify` 成功后执行 Final 模式：

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass `
  -File .\ops\release\Invoke-ApiStationReleaseAcceptance.ps1 `
  -Mode Final
```

报告固定写入 `target/release-acceptance/release-acceptance.json`。它只含固定检查编号/状态、测试计数、JAR 文件名/字节数/SHA-256 和预定义外部前置项，不含绝对路径、用户/Client/IP/requestId、订单/交易号、号码/短信/验证码、Secret/签名/nonce、原始异常或外部响应正文。报告是当前构建的本地证据，不是签名或远端证明，不应作为不可变发布来源。

Pester 安全契约入口：

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass `
  -File .\ops\release\Test-ApiStationReleaseAcceptance.ps1
```

它覆盖源码证据、固定报告白名单、连续迁移、仓库残留拒绝、JAR 内容/哈希和 Surefire 汇总，并证明包装器能传播合成失败。最终测试数字只以项目根目录 `开发日志.md` 第 1 节为准。

## 失败与回退

任一项目内检查失败都会返回非零并把候选状态写为 `REJECTED`；不得通过删除检查、伪造报告或把外部前置项改成已完成来放行。门禁本身不修改业务状态，回退只需停止使用该候选并保留上一已验证 release；应用回滚继续遵循 `ops/deployment`，数据库保持 Flyway 向前，数据异常遵循独立备份/事故流程。
