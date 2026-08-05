# ApiStationWeb

ApiStationWeb 是 ApiStation 的独立 Vue 3 + TypeScript 网站前端，包含用户中心与管理后台。网站仅使用后端 `/api/**`、`/admin-api/**` Session/CSRF 契约，不在浏览器中调用 `/open-api/**` 或保存 HMAC Client Secret。

完整页面范围和接口约束见 [前端开发文档](../docs/planning/前端开发文档.md)。

## 环境要求

- Node.js 22.13 或更高版本；当前验证版本为 22.17.0。
- npm 11；实际依赖版本以 `package-lock.json` 为准。
- ApiStation 后端默认监听 `http://127.0.0.1:8080`。
- 完整浏览器验收复用本机安装的 Google Chrome 和 Microsoft Edge；不会由安装脚本下载浏览器。未安装的 Firefox/Safari 不属于当前已验证范围。

## 安装与运行

```powershell
npm.cmd ci
npm.cmd run dev
```

开发服务器默认监听 `http://127.0.0.1:5173`，并将完整路径段 `/api`、`/admin-api`、`/actuator` 代理到后端；例如页面路由 `/api-clients` 不会被 `/api` 规则代理。只在本机后端端口变化时为当前进程设置非敏感变量：

```powershell
$env:VITE_BACKEND_TARGET='http://127.0.0.1:8081'
npm.cmd run dev
```

`VITE_*` 变量会进入浏览器构建物，禁止在其中放置密码、Token、Client Secret、签名密钥或数据库信息。

鲁班人工对账入口默认关闭。只有部署方确认当前后端满足 `prod`、鲁班启用和 ADMIN 权限条件时，才可为当前前端构建设置非敏感开关：

```powershell
$env:VITE_LUBAN_RECONCILIATION_ENABLED='true'
npm.cmd run build
```

该开关只控制导航显示和页面是否发起既有只读请求，不是能力发现或授权机制；后端 Profile、供应商开关、Session/ADMIN 权限和外部依赖仍是最终边界。禁止把鲁班 APIKEY 或其他秘密放入任何 `VITE_*` 变量。

## 验证命令

```powershell
npm.cmd run lint
npm.cmd run typecheck
npm.cmd run test
npm.cmd run build
npm.cmd run e2e
npm.cmd run release:check
```

完整前端父功能验收可执行：

```powershell
npm.cmd run verify
```

`npm.cmd run e2e` 使用 4173 的 Vite 入口和 8089 的隔离合成 API，不连接 Java、MySQL、Redis 或真实供应商。`npm.cmd run verify` 依次执行 lint、类型检查、Vitest、生产构建、制品检查，再由单个 4173 同源服务器向 Chrome 与 Edge 提供 `dist` 和合成契约 API。执行前应确保 4173/8089 未被其他进程占用。测试服务器的 `/api/__e2e/**` 仅用于重置合成状态和注入单次受控故障，不是后端或生产部署接口。

发布检查会拒绝 sourcemap、开发客户端、本地后端绝对地址、环境秘密名、一次性测试值和超出预算的 JS/CSS/总制品。该本地同源拓扑验证的是生产制品及浏览器契约，不能替代真实 TLS、反向代理、CDN、数据库或供应商部署验收。

## 当前页面

- `/login`：登录。
- `/register`：注册。
- `/dashboard`：登录后工作台。
- `/products`：国家、服务与当前可售 SKU 筛选及幂等下单入口。
- `/orders`：本人订单分页、状态和关键词查询。
- `/orders/:orderNo`：本人订单详情、历史、有界轮询和安全取消；短信区域明确标记网站接口缺口。
- `/wallet`：本人钱包账户、可用/冻结余额和三位币种开户。
- `/wallet/recharges`：显著标识的 TEST 充值、记录筛选及字段白名单详情。
- `/wallet/transactions`：只读资金流水筛选、分页和前后余额事实详情。
- `/api-clients`：本人 API Client 列表、筛选、分页和当前密码再认证创建。
- `/api-clients/:clientId`：本人 Client 详情、一次性 Secret 轮换、禁用和 IP/CIDR 白名单。
- `/settings/security`：修改密码，成功后退出当前会话。
- `/admin`：仅 ADMIN 角色可访问的管理入口。
- `/admin/catalog/countries`、`/admin/catalog/services`、`/admin/catalog/skus`：ADMIN 主数据筛选、分页、详情和受版本保护的维护。
- `/admin/orders`、`/admin/orders/:orderNo`：ADMIN 全量订单、详情和独立状态历史，只读。
- `/admin/wallet/accounts`：ADMIN 钱包账户查询与带原因的启用/冻结。
- `/admin/wallet/recharges`、`/admin/wallet/transactions`：ADMIN 充值单与只追加资金流水查询，只读。
- `/admin/risk/rate-limits`、`/admin/risk/blacklists`：ADMIN 限流/黑名单规则筛选、详情和受版本保护的维护；黑名单主体只展示不可逆摘要。
- `/admin/risk/events`：ADMIN 风险事件查询、详情和 OPEN 事件处置；JSON 只作转义后的只读展示。
- `/admin/audit/operations`：ADMIN 操作审计查询与白名单详情，只读。
- `/admin/providers/luban/reconciliations`：由非敏感构建开关控制入口的 ADMIN 鲁班对账，只读；后端未启用或依赖不可用时安全降级。
- `/forbidden`、`/service-unavailable` 和 404 安全状态页。

`WEB-001` 至 `WEB-008` 已全部完成：页面共用 API/DTO、受控查询与分页、无损金额/时间、商品订单、钱包、API Client、管理业务、风控/审计/条件对账和发布验收均已交付。ADMIN 规则和主数据写入均在操作前读取最新实体，提交字符串 version 与原因；409 或结果未知只回读且不自动重放。管理订单、充值单、资金流水、操作审计和鲁班对账保持只读，不提供强制订单终态、退款、补单、调账或供应商状态修改。后端接口缺口与外部验收限制见根目录《前端开发文档》第 12、15 节。

阶段 8 只用于后端鲁班接码平台适配；供应商 APIKEY、上游调用和 `/setup` 配置表单始终不进入本前端工程。鲁班人工对账已作为 ADMIN 条件只读页面交付本地契约实现，接口仅在后端 `prod` 且明确启用鲁班时存在；真实对账验收仍依赖 `P8-008`，不能由前端开关替代。

## 安全边界

- 所有请求使用同源相对路径和 `credentials: include`。
- 登录成功或既有会话恢复后，从 `/api/auth/csrf` 获取动态请求头名与令牌。
- 除登录和注册外，修改请求缺少 CSRF 时在浏览器侧失败关闭。
- HTTP Client 按浏览器实际 URL 规范化结果校验同源，明确拒绝跨域地址以及规范化后的 `/open-api/**`。
- Long/BigDecimal JSON 数字由无损解析器先保留为字符串。
- 密码只保留在当前表单内存中，提交完成或失败后立即清除。
- 未知异常只显示稳定安全文案；Request ID 可用于后端排障。
- 全部模态框使用统一焦点圈定、Escape 关闭约束和触发点恢复；跳转链接及客户端路由把键盘焦点送入主内容。
- 生产制品默认不生成 sourcemap，并由发布门禁检查体积、CSP、开发目标和敏感值残留。
