# 数据库备份与隔离恢复

本目录提供 MySQL 8 逻辑备份、隔离恢复和到期清理脚本。脚本只处理 Flyway 管理的 ApiStation schema，不修改 V1–V11，也不创建、删除或覆盖恢复数据库。

## 安全边界

- `DB_PASSWORD` 只能由调用方注入当前 PowerShell/Maven 子进程；脚本没有密码参数，不把密码拼入命令行、清单或输出。`APISTATION_BACKUP_MANIFEST_HMAC_KEY` 必须由秘密管理设施另行注入 Base64 编码的至少 32 字节独立随机材料，脚本拒绝与数据库密码复用。
- 备份目录必须是仓库外的绝对路径，不能是盘符根目录。备份名由脚本生成且不覆盖已有文件。
- `mysqldump` 使用 `--single-transaction`、`--quick`、`--hex-blob` 和 `--skip-add-drop-table`；备份前要求所有业务表均为 InnoDB。
- dump 与清单会收紧为当前 Windows 身份可访问；ACL 无法收紧时，脚本删除本次产物并失败。
- v2 清单记录 HMAC-SHA256 认证标签、SHA-256、字节数、到期时间和 Flyway/表/列/索引/外键/检查约束/例程/事件/触发器计数；恢复先验证可信标签和完整性，再从同一已校验且禁止替换的 SQL 文件句柄送入 MySQL。过期、字段缺失、伪造、重解析点或被修改的备份不能恢复；旧 v1 清单必须重新生成，不会静默降级。
- 恢复只接受 `apistation_restore_<12 位小写十六进制>`，确认值必须逐字相同，目标必须由操作者预先创建且不含表、视图、例程、事件或触发器。脚本不接受当前开发库或生产库名称。
- dump 不包含删表语句。目标在检查后若出现并发建表，恢复会失败，而不会先删除该表。
- 备份清理只删除本目录脚本生成且清单已到期的文件对；删除不等同于存储介质安全擦除，生产保留/介质销毁策略需由部署平台负责。

备份账号应是专用最小权限账号，仅具备读取业务 schema 及导出视图、触发器、事件和例程元数据所需权限；不要复用应用写账号。恢复账号只应授权到预先创建的隔离目标。账号和授权方案属于部署配置，不写入本项目。

## 生成备份

调用前由秘密管理设施向该 PowerShell 子进程分别注入 `DB_PASSWORD` 和 `APISTATION_BACKUP_MANIFEST_HMAC_KEY`，然后执行。两者不得相同或互相派生；实际值不得写入命令、配置、文档或日志：

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\ops\database\New-ApiStationBackup.ps1 `
  -Database '<source_database>' `
  -DestinationDirectory 'D:\ApiStation-Backups' `
  -Server '<mysql_host>' `
  -Port 3306 `
  -Username '<backup_user>' `
  -MySqlBinDirectory 'C:\Program Files\MySQL\MySQL Server 8.0\bin' `
  -RetentionHours 24
```

成功后目录中只有一份 `apistation-backup-*.sql` 和对应 `.manifest.json`。不要展开、提交、复制到日志目录或无边界保留它们。

## 恢复到隔离目标

先由受控管理员连接明确创建一个全新空库，字符集/排序规则与源库一致。不要删除、重建或复用当前开发库，也不要把恢复目标指向任何含真实数据的库。创建后使用只授权到该隔离库的恢复账号执行：

```powershell
$target = 'apistation_restore_0123456789ab'
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\ops\database\Restore-ApiStationBackup.ps1 `
  -BackupPath 'D:\ApiStation-Backups\apistation-backup-YYYYMMDDTHHMMSSZ-xxxxxxxxxxxx.sql' `
  -TargetDatabase $target `
  -ConfirmTargetDatabase $target `
  -Server '<mysql_host>' `
  -Port 3306 `
  -Username '<restore_user>' `
  -MySqlBinDirectory 'C:\Program Files\MySQL\MySQL Server 8.0\bin'
```

恢复失败时脚本保留隔离目标供诊断，不会回写源库。清理该库前必须再次通过 `information_schema.SCHEMATA` 核实完整名称、确认它符合隔离命名规则，并确认没有应用流量指向它；随后由管理员只删除该一个目标库。

## 到期清理

```powershell
$directory = (Get-Item -LiteralPath 'D:\ApiStation-Backups').FullName.TrimEnd('\', '/')
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\ops\database\Remove-ExpiredApiStationBackups.ps1 `
  -BackupDirectory $directory `
  -ConfirmDirectory $directory `
  -Confirm:$false
```

先使用 `-WhatIf` 检查目标。只有格式完整、HMAC/大小/SHA-256 均有效且确已到期的 v2 文件对才会被清理；损坏、伪造、字段缺失、孤立或未到期对象保留并需人工隔离。

## 自动化演练门禁

`DatabaseBackupRestoreDrillMySqlIntegrationTests` 默认跳过。显式设置 `RUN_MYSQL_BACKUP_RESTORE_DRILL=true` 后，它会：

1. 生成两个随机且未占用的源/恢复库名；
2. 在隔离源库执行 Flyway V1–V11 并写入非敏感受控数据；
3. 调用本目录备份/恢复脚本，先证明仅含合成例程的目标会在导入前拒绝，再恢复到真正空目标；
4. 比对迁移、结构指纹、全表行数、四位金额、订单—历史—资金引用、V6/V7/审计引用和密文；
5. 使用只读连接与 Hibernate `validate` 启动应用；
6. 在 `finally` 中仅按固定名称规则删除两个隔离库和仓库外临时备份。

门禁账号需要创建/删除上述随机测试库的权限，只能在明确可销毁的本地或专用测试 MySQL 实例执行。

不依赖 MySQL 的脚本安全契约由默认 Maven 测试在 Windows 上调用以下可靠包装入口；包装会固定使用进程级 ExecutionPolicy Bypass，并在 Pester 无测试或任一失败时返回非零退出码：

```powershell
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File .\ops\database\Test-ApiStationDatabaseBackup.ps1
```
