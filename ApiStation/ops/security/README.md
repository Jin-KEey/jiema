# 敏感数据扫描

`Invoke-ApiStationSensitiveDataScan.ps1` 检查生产源码/配置、`ops` 运维脚本、编译类，以及最终构建后的 JAR、Surefire 报告、性能报告、上线验收报告和本地日志。命中时只输出规则编号和相对文件位置，不输出匹配正文。

```powershell
# 开发期：生产源码、配置和 target/classes
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File .\ops\security\Invoke-ApiStationSensitiveDataScan.ps1 -SourceAndClassesOnly

# 完整 verify 后：再包含 JAR、测试报告、性能报告和日志
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File .\ops\security\Invoke-ApiStationSensitiveDataScan.ps1
```

扫描通过不等于对任意秘密格式做出无限保证；新增凭据类型时必须同时扩展高置信规则和合成失败夹具。扫描器不得读取仓库外凭据文件、数据库、备份正文或外部秘密管理平台。
