# ApiStation 部署与回滚

本目录提供与部署平台无关的 release 制品、健康晋级和应用版本回滚契约。脚本只管理仓库外的本地 release 目录和 `deployment-state.json`，不启动服务、不猜测 Nginx、容器编排、Windows 服务或云厂商协议，也不创建、删除、恢复或覆盖任何数据库。

包含前端、服务器拓扑、全部生产环境变量、当前待补信息和上线检查表的项目级说明见 [服务器部署指南](../../../docs/deployment/服务器部署指南.md)。

## 安全边界

- `DeploymentRoot` 必须是仓库外、非盘符根目录、非 UNC 路径的绝对目录，并且调用时必须逐字确认。release ID 只允许有限字符，已存在的 release 不能覆盖。
- 发布入口要求调用方提供受信构建流程得到的完整 SHA-256。脚本复制 JAR 后再次核对字节数和 SHA-256，并写入不含秘密的 `release.json`；JAR、manifest 和状态文件都不得放入源码仓库或通过日志展开。
- 脚本不接收数据库密码、Redis 密码、API 主密钥、供应商 Secret 或任何 Token 参数。Secret 只在启动候选应用的当前子进程环境或受控 Secret Manager 中注入，不能进入 release manifest、命令行、状态文件或日志。
- 生产晋级和回滚都必须通过 loopback health/readiness URL；非 loopback 地址需要显式批准，健康响应必须是 HTTP 200、`status=UP` 且不暴露 `components`/`details`。只有明确的 test-only rehearsal 才能显式跳过 health gate。
- 回滚只把已验证的上一 JAR 写回 release 状态，不删除 release、不修改 Flyway、订单、资金或审计事实。状态损坏、release 缺失、哈希不符或没有上一版本时均失败关闭。

## 版本与数据库顺序

当前生产配置使用 `ddl-auto=validate`、Flyway `baseline-on-migrate=false` 和 `server.shutdown=graceful`（关闭阶段超时 30 秒）。每次发布前必须：

1. 核对制品 SHA-256、版本、构建报告和最终敏感数据扫描结果。
2. 按 [数据库备份运维说明](../database/README.md) 完成可验证的仓库外备份，并确认恢复路径可用。
3. 只允许向前执行新增 Flyway；先验证迁移与旧版本应用兼容，再启动候选版本。禁止 `flyway clean`、修改任何已执行迁移或用应用回滚自动降级数据库结构。
4. 由部署平台注入生产 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`REDIS_HOST` 及已启用功能所需的独立密钥；脚本只核对变量是否由平台提供，不读取或输出变量值。

P7-008 本身不新增迁移；此后 P8 已新增并在隔离 MySQL 验证 V11，候选 schema 为 V1–V11、27 张业务表。实际生产目标升级前仍必须核对其当前版本，并单独评审“应用回滚但数据库保持向前”的兼容窗口。

## 发布步骤

以下示例使用仓库外的明确目录；实际值由部署平台或运维人员按环境填写，不能把示例路径当作生产目标。示例中的本地 `Get-FileHash` 只用于隔离演练；生产 `ExpectedSha256` 必须来自受信构建输出或独立发布证明，不能在收到来源不可信的 JAR 后就地重算并把结果当作认证。

```powershell
$env:JAVA_HOME = 'D:\java1\JDK\JAVA21'
$artifact = (Resolve-Path '.\target\ApiStation.jar').Path
$hash = (Get-FileHash -LiteralPath $artifact -Algorithm SHA256).Hash
$root = 'D:\ApiStation-Deploy\prod'

powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass `
  -File .\ops\deployment\Publish-ApiStationRelease.ps1 `
  -ArtifactPath $artifact `
  -ExpectedSha256 $hash `
  -DeploymentRoot $root `
  -ConfirmDeploymentRoot $root `
  -ReleaseId '20260804-001' `
  -EnvironmentName prod
```

发布脚本只完成不可覆盖的 staging。部署平台随后在独立候选槽启动该 release，并用当前子进程环境注入配置和 Secret；候选应用必须先通过健康/就绪检查，再由平台逐步放量。通过 loopback 健康门禁后晋级：

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass `
  -File .\ops\deployment\Promote-ApiStationRelease.ps1 `
  -DeploymentRoot $root `
  -ConfirmDeploymentRoot $root `
  -ReleaseId '20260804-001' `
  -EnvironmentName prod `
  -HealthUri 'http://127.0.0.1:18080/actuator/health/readiness'
```

灰度流量、连接排空、进程启动/停止和反向代理切换属于部署平台适配器；本目录只提供不可猜测的 release 状态事实。旧版本在观察窗口内保留，不能因为晋级成功立即删除。

## 回滚步骤

先由平台停止向候选版本放量、排空连接，并在独立候选槽启动状态文件中的上一 release。上一 release 通过同一健康门禁后执行：

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass `
  -File .\ops\deployment\Rollback-ApiStationRelease.ps1 `
  -DeploymentRoot $root `
  -ConfirmDeploymentRoot $root `
  -EnvironmentName prod `
  -HealthUri 'http://127.0.0.1:18080/actuator/health/readiness'
```

回滚是一次性的：成功后状态不再保留第二个“上一版本”，避免重复命令在未复核流量和版本兼容性时来回切换。需要再次发布时必须重新 staging 和晋级。若故障来自不可逆数据库迁移、数据格式或外部供应商结果未知，禁止脚本自动恢复数据库；应停止放量、保留现场，按备份恢复演练和独立事故流程处理。

## 可重复安全契约

不依赖真实数据库或生产服务的契约测试：

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass `
  -File .\ops\deployment\Test-ApiStationDeployment.ps1
```

覆盖路径确认、仓库外隔离、制品 hash、不可覆盖 release、manifest 篡改、生产 health gate、最小 health 响应、双版本晋级和一次性回滚。`DeploymentSafetyContractTests` 先证明合成 Pester 失败会返回非零，再执行正式契约。

真实部署只允许在隔离或预生产目标执行一次必要演练；不得指向当前开发库、含真实数据的数据库或公网目标。演练结束必须核实精确进程、端口、临时目录和测试数据库均无残留。
