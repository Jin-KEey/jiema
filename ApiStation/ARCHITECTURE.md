# ApiStation 模块化架构

ApiStation 当前采用模块化单体架构。所有业务模块位于 `com.apistation` 的直接子包中，由 ArchUnit 测试持续检查边界。

独立网站前端位于同级 `ApiStationWeb`，采用 Vue 3 + TypeScript。它只消费 `/api/**`、`/admin-api/**` 和受限 Actuator 网站契约，不进入 Java 模块依赖图，也不访问数据库或后端 `internal` 类型。生产优先同源部署，开发期由 Vite 代理固定前缀；HTTP Client 强制相对路径、Cookie 凭据、动态 CSRF、无损 JSON 数字和安全 Request ID，并明确拒绝 `/open-api/**`。用户与管理员共用 `/login`，历史 `/admin/login` 仅兼容重定向；登录后目标和后台路由仍由后端 Session/角色决定。客户 OpenAPI HMAC Secret 只属于服务端客户，不能进入浏览器前端。前端菜单和路由守卫只改善体验，后端 Session、角色、所有权和 CSRF 始终是最终权限边界。

商品与订单前端保持后端事实边界：一次新下单动作只在浏览器内存生成一个幂等键，结果未知不自动重放；订单列表不轮询，详情只使用一个有界退避轮询器，并在隐藏页降频、终态、20 分钟用户可见窗口到期或卸载时停止；取消携带后端 version 和用户原因，冲突或结果未知只重新读取状态。接码内容只通过网站 Session 下的本人 reception 契约读取，不调用客户 OpenAPI、数据库或内部消息类型；窗口到期时清除页面号码、短信、验证码和复制态引用。

身份信息前端只投影 V13 商品、库存和购买契约。用户购买动作使用内存幂等键，姓名和身份证号仅在购买后严格 20 分钟内存在于用户查询结果和页面内存，到期后从购买记录列表移除。管理页允许 ADMIN 手工添加、Excel 导入和删除未使用库存；删除要求原因和二次确认，已使用记录没有删除入口。前端隐藏和后端查询过滤都不删除购买、资金、订单、审计或管理员事实。

钱包前端同样只投影后端资金事实：账户可用/冻结余额、充值单和只追加流水分别展示，浏览器不汇总、反推或生成余额与流水。开户结果未知先重读账户；TEST 充值每个新用户动作只在内存生成一个幂等键，未知结果只有用户显式确认才同键重试，并持续标识为非真实支付。充值和流水详情采用字段白名单，流水页面没有调账、退款、冻结、解冻或其他资金写入口。

API Client 前端只管理当前用户的凭据生命周期，不形成浏览器 OpenAPI 调用面。创建结果未知时只刷新本人列表并要求人工核对；Secret 轮换、禁用和 IP 白名单更新提交详情最新字符串 version、原因和当前密码，409、传输异常或 5xx 后只回读最新详情并要求显式重新确认。当前密码每次提交即清除；一次性 Secret 默认遮罩，只保留在专用组件内存，关闭即清除，剪贴板失败不携带原值。浏览器不提供签名器、OpenAPI 代理、Secret 持久化/下载缓存或供应商配置入口。

管理业务前端只投影既有 ADMIN 契约。国家、服务和 SKU 的创建、完整更新、状态与删除共用受控表单，更新类操作先读取最新实体并提交字符串 version 与原因；冲突或结果未知只回读事实，不自动覆盖或重放。管理订单及历史完全只读；钱包账户、充值单和只追加流水分开呈现，唯一管理写入是账户 `ACTIVE/FROZEN` 状态修改，且操作前重读、二次确认。充值与流水详情不显示幂等键，页面没有强制订单终态、退款、补单、冻结金额、解冻或任意调账入口。前端 `requiresAdmin` 与导航可见性不替代后端 ADMIN、Session 和 CSRF。

风控、审计与条件对账前端继续保持这些边界。限流和黑名单更新/状态修改先读取最新 version、要求原因与二次确认，冲突或结果未知只回读；黑名单主体摘要不可逆编辑，改变 scope 时必须显式提供新主体。风险事件只处置 `OPEN`，事件 JSON 使用无 HTML 注入的只读展示；操作审计完全只读，并与风险事件、订单历史、资金流水、调用日志、指标和告警分开。`VITE_LUBAN_RECONCILIATION_ENABLED` 只是非敏感构建期开关，只控制导航和只读请求；后端 prod+enabled+ADMIN 仍是最终条件。对账页面只渲染受控关联摘要、来源、状态、成本/币种、短信存在标志和观测时间，不接收 APIKEY、不展示上游标识或号码，也不允许修改供应商状态。

前端发布门禁不进入 Java 模块或生产业务拓扑：Playwright 在开发态使用 Vite 加隔离合成 API，在发布态使用单端口服务器同时提供 `dist` 与合成契约 API；测试专用重置/故障注入路径只存在于该服务器。生产源码仍只认识正式相对路径。门禁覆盖 Chrome/Edge 关键用户与 ADMIN 流程、Session/CSRF 和 403/409/429/503 失败路径，并对 sourcemap、本地后端目标、敏感夹具、制品预算和 CSP 失败关闭。所有模态框通过单一指令维护初始焦点、Tab 圈定、Escape 约束与触发点恢复，路由切换把焦点移到主内容；这些体验层保护不替代后端权限或事务边界。

## 模块

| 模块 | 职责 |
| --- | --- |
| `auth` | 用户、认证、角色和权限 |
| `product` | 国家、服务项目、SKU 和价格 |
| `order` | 订单创建、状态机、供应商流转、取消、超时和消息完成 |
| `wallet` | 余额、冻结、扣款、解冻和退款 |
| `provider` | 供应商适配、Mock 流程编排、商品映射和路由 |
| `message` | 敏感文本保护、短信接收、去重和验证码提取 |
| `identity` | 身份商品配置、加密库存、幂等购买和用户限时投影 |
| `openapi` | 客户 API、签名、幂等和限流入口 |
| `risk` | 风控规则、黑名单和风险事件 |
| `admin` | 管理后台用例和接口入口 |
| `common` | 跨模块公开的基础类型、运行指标/告警通知契约和架构约束 |

`auth` 模块当前已经实现注册、网站会话登录、基础授权、密码修改、用户状态管理和管理员操作审计纵向切片：`api` 提供稳定认证错误码、可安全放入会话的当前用户类型、供其他模块调用的 `OperationAuditWriter` 窄审计契约，以及允许其他模块单向贡献会话刷新后过滤器的 `AuthenticatedRequestFilterProvider`；`domain` 保存用户状态、失败锁定、密码更新、登录/操作审计实体及仓储契约；`application` 负责用户名规范化、统一密码策略、密码编码/比较、注册事务、登录失败计数、会话用户刷新、受控状态转换、审计脱敏和查询编排；`infrastructure` 提供 JPA 仓储、Specification 分页筛选、数据库用户加载、每次认证请求的状态/角色复核、服务端会话安全上下文、统一 401/403 输出和失败关闭的路径矩阵；`web` 提供注册、登录、当前用户、CSRF Token、退出、修改密码、管理员状态和管理员审计查询接口。新用户与默认 `USER` 角色在同一事务中写入；成功状态变更与成功审计使用同一事务，业务拒绝的失败审计使用独立事务尽力记录；`/api/**` 要求登录，`/admin-api/**` 要求 `ADMIN`，方法级可以继续使用 `@PreAuthorize`；网站端使用 `JSESSIONID` 会话，开放 API 继续采用独立的 API Key/签名边界。扩展点只暴露 Servlet `Filter`，由 auth 在内部固定放到会话刷新过滤器之后，避免 auth 反向依赖具体风控模块。

P1-007 已验证既有会话会即时装载数据库中的角色授予和撤销；账号有效锁定、禁用或逻辑删除会使会话失效，过期临时锁会在请求时恢复。阶段 1 的测试覆盖和延后边界记录在 [AUTH_TEST_MATRIX.md](./docs/testing/AUTH_TEST_MATRIX.md)。V8 权限码当前不作为运行时 Authority，等具体后台功能需要细粒度权限时再引入，避免在没有使用者时提前扩展授权模型。

`product` 模块已完成 P2-001 国家/地区、P2-002 服务项目、P2-003 商品 SKU/价格管理、P6-004 开放目录读取边界和 P6-005 公开 SKU 身份解析：`api` 提供稳定商品错误码、公开状态、供订单模块按内部 ID 读取不可变可售快照的 `SellableProductCatalog`，供开放 API 按公开编码筛选/查询的 `SellableProductReader`、查询、分页和无数据库 ID 视图，以及把公开编码解析为隐藏内部 ID 的 `ProductSkuIdentityReader`；`domain` 映射 V2 的三张商品表，SKU 价格使用 `BigDecimal`/`DECIMAL(19,4)`，并维护关联对象、状态、乐观锁和软删除；`application` 编排编码大写规范化、代码与业务维度双重唯一竞态、关联对象可用性、稳定分页、历史引用保护与操作审计，开放读取与订单读取复用同一 SKU/国家/服务可售判定；`infrastructure` 使用 JPA Specification 和窄 JDBC 引用检查；`web` 提供 ADMIN 管理 CRUD/上下架接口，以及登录用户有效国家、服务和可售商品列表。身份读取器仅供跨模块用例解析，不把 ID 暴露到 HTTP。product 只依赖 `auth.api.OperationAuditWriter`，不访问 `auth.internal`；成功写操作和成功审计同事务，失败审计沿用尽力记录策略。

`wallet` 模块已完成 P2-004 钱包账户和 P2-005 资金流水，并已实现 P2-006 模拟充值纵向切片：`api` 提供稳定钱包错误码、账户/充值状态、资金类型/方向、供其他模块调用的 `WalletLedger` 窄记账契约，以及无副作用的 `WalletBalanceReader` 余额快照契约；`domain` 精确映射 V4 `wallet_account`、`wallet_recharge_order` 和只追加的 `wallet_transaction`，维护非负余额、固定四位小数、充值状态机、乐观锁、前后余额快照和引用关系；`application` 编排显式幂等开户、TEST 模拟充值，以及充值、冻结、扣款、解冻、退款五类固定方向记账，使用用户行锁、用户级幂等键和引用累计额度保证并发一致性，充值单 `PENDING → PAID`、账户更新与流水追加同事务；`infrastructure` 使用 JPA Specification 提供账户/充值单/流水稳定分页，以窄 JDBC 端口锁定用户行；`web` 提供本人账户、充值单和流水接口，以及 ADMIN 查询/账户状态接口，唯一资金写入 HTTP 入口是只能给当前用户本人活动账户充值的 TEST 模拟充值。wallet 只依赖 `auth.api.OperationAuditWriter`，不访问 `auth.internal`；订单等其他模块只能通过 `wallet.api` 的公开契约读取或记账。

`order` 模块已实现 P2-007 创建订单、P2-008 订单资金、P2-009 查询分页、P2-010 本人取消、P2-011 状态历史、P3-007 供应商状态编排及 P6-005 开放创建用例边界：`api` 提供稳定订单错误码、完整订单状态枚举、`OrderFunds`/`OrderFundResult`、`OrderMessageCompletion`、只向编排方开放的 `OrderProviderWorkflow`，以及供网站与开放入口共用的 `CustomerOrderCreator` 创建契约；`domain` 精确映射 V5 `sms_order` 和 `sms_order_status_log`，保存商业快照并定义取消、超时、供应商分配和消息完成规则；`application` 在创建事务中把用户 `FOR UPDATE` 作为第一条数据库操作，再完成用户范围幂等重查、公开 SKU 解析或内部 SKU 读取、可售、限购、首条历史和 `WalletLedger(FREEZE)`。该顺序既保持用户锁→订单锁约束，也避免 MySQL `REPEATABLE_READ` 在等待用户锁前建立旧快照；同一用户的不同 API Client 共享业务幂等，签名 nonce 不参与订单幂等。供应商短事务再推进 `CREATED → ALLOCATING → NUMBER_ALLOCATED → WAITING_MESSAGE`，明确失败进入 `FAILED` 并调用 `OrderFunds.unfreeze`。取消、超时、供应商流转和消息完成均沿用用户行锁→订单悲观锁并锁后重查；消息完成只允许 `WAITING_MESSAGE`，原子写入接收/完成时间、两条 SYSTEM 历史并调用 `OrderFunds.debit`，已完成重放不重复写入。四个仍占用冻结资金的非终态均可取消或到期并原子解冻；任一步失败整体回滚。客户订单、历史和 OpenAPI 读取统一要求 `createdAt + 20 分钟` 与订单自然 `expiresAt` 两个截止点都严格晚于当前时刻，列表筛选下推到数据库，精确边界按不存在处理；ADMIN 查询不应用该投影过滤。`infrastructure` 使用 JPA Specification、悲观锁和窄 JDBC 用户锁；`web` 提供登录用户创建、本人查询/取消/历史及 ADMIN 全量查询/历史，没有任意资金 HTTP 接口。order 只依赖 `product.api` 和 `wallet.api`，不依赖 provider/message，避免编排形成模块环；所有 GET 均为只读且无订单、状态或资金副作用。

`identity` 模块映射 V13 的单例商品配置、身份库存和购买事实。姓名与身份证号使用独立敏感文本保护器保存认证密文，身份证号另保存确定摘要用于数据库唯一约束；购买事务锁定用户和库存，复用 `WalletLedger` 的冻结/扣款幂等链后把库存一次性标为已使用。客户购买历史在 JDBC 查询中下推 `purchased_at > now - 20 分钟`，响应附带确定的 `expiresAt`，精确边界及过期幂等重放返回安全不存在/过期结果且不再次解密或扣款。ADMIN 可以手工添加或批量导入；删除先对库存行加悲观锁，并以 `DELETE ... WHERE used = 0` 再确认，只允许未使用记录。成功维护写入仅含库存 ID、来源和原因白名单的操作审计，不保存姓名、身份证号或原始请求；购买、资金和已使用库存事实不因客户投影到期而删除。

P2-012 已在纵向切片之上建立商品、钱包和订单的跨模块验收层：H2 Web/事务测试使用真实应用服务和 HTTP 边界完成“可售商品 → 开户充值 → 创建冻结 → 查询/历史 → 取消解冻”，并通过同时间排序、双请求余额竞争和状态历史故障注入验证稳定分页、锁顺序与原子回滚；显式 MySQL 门控在外层事务中验证 V2/V4/V5 的精确金额、版本、幂等键和流水引用映射。该验收层只增加测试，不改变模块依赖、生产 API 或 Flyway；完整覆盖与延后边界见 [P2_INTEGRATION_TEST_MATRIX.md](./docs/testing/P2_INTEGRATION_TEST_MATRIX.md)。

`provider` 模块已完成统一供应商公开契约：`provider.api.SmsProvider` 接受本地订单/SKU/国家/服务语义，以及由内部路由在尝试创建时锁定的上游商品编码、成本和币种快照，统一提供号码申请、状态查询、取消/释放和短信拉取；结果使用归一化外部引用、号码、有效期、成本/币种、申请状态和消息批次，不暴露原始响应、凭据或 SDK 类型。`SmsProviderFailureType` 与 `SmsProviderRetryDisposition` 区分不可重试、同供应商重试、切换供应商和先对账四种处置，读取超时与结果未知分别建模。号码、短信正文和幂等键的 `toString()` 已脱敏，稳定异常不接受上游原始消息或异常原因。ArchUnit 约束 `provider.api` 只能依赖 JDK、本包和 `common.api`；契约不负责订单状态、钱包或事务编排。

P3-002 已在 `provider.internal.infrastructure` 实现仅对 `dev`/`test` profile 生效的 `MockSmsProvider`。它使用两个 `ConcurrentHashMap` 和单调序列在内存中维护申请，生成 `000000` 项目内部前缀的 16 位纯测试号码、零成本 CNY 和 20 分钟有效期；同一幂等键与相同业务参数并发调用只生成一个申请，不同业务参数复用同键映射为稳定 `CONFLICT`。查询和取消同时校验订单号与外部申请引用，首次取消返回 `CANCELLED`，重放返回 `ALREADY_CLOSED`，后续查询可见 `CANCELLED`。P3-002 完成时短信能力尚未启用，随后由 P3-003 扩展；Mock 不访问数据库、Redis 或 HTTP，且架构测试持续限制其依赖范围。

P3-003 已为 Mock 增加延迟短信和验证码：内部 `MockSmsProviderProperties` 通过 `apistation.provider.mock` 绑定非负且小于号码有效期的消息延迟、必须含 `{code}` 的短信模板和 4–10 位数字验证码，默认分别为 2 秒、受控模板和测试码；其字符串输出隐藏模板与验证码。每次号码申请固化消息到达时间和渲染内容，到达前拉取返回不可变空批次，到达边界后申请状态转为 `COMPLETED`，首次及后续并发拉取均返回相同外部消息 ID、正文和接收时间；`receivedAfter` 使用严格时间游标过滤已消费消息。到达前取消会永久阻止消息生成，到达后申请已完成且不能再取消。完整短信仍只存在于公开消息值对象中，其 `toString()` 和批次输出保持脱敏；实现仍为纯内存且无数据库或网络副作用。

P3-004 已增加内部 `MockSmsProviderScenario`，可通过类型安全配置或包内测试场景提供器稳定切换 `SUCCESS`、`NO_STOCK`、`ACQUIRE_OUTCOME_UNKNOWN`、`QUERY_TIMEOUT`、`MESSAGE_TIMEOUT`、`CANCEL_OUTCOME_UNKNOWN`、`TEMPORARILY_UNAVAILABLE` 和 `UNKNOWN_ERROR`。无库存、临时不可用和未知异常在创建前失败且不生成号码；读取超时在状态/消息变更前返回 `TIMEOUT`，并携带最长 1 分钟的受控 `retryAfter`；申请结果未知只让首次响应失败但保留一个可幂等恢复的申请，取消结果未知只执行一次取消且重放可观察终态。所有场景直接返回稳定 `SmsProviderException`，不使用睡眠、随机概率、数据库、Redis 或网络，也不把号码、正文、验证码、幂等键或原始异常写入错误信息。

P3-005 已在 `order` 模块实现订单超时调度。`OrderTimeoutJob` 固定单轮上海业务时间截止点，使用 V5 `idx_sms_order_status_expire` 筛选到期 `CREATED`、`ALLOCATING`、`NUMBER_ALLOCATED`、`WAITING_MESSAGE`，并按 `(expiresAt,id)` keyset 游标分页，配置限制单页和单轮总量；每个候选交给 `OrderTimeoutProcessor` 的独立 `REQUIRES_NEW` 短事务，沿用用户行锁→订单悲观锁顺序并锁后重查。合法订单原子转为 `EXPIRED`、追加 `ORDER_EXPIRED`/SYSTEM 历史并通过 `OrderFunds.unfreeze` 释放冻结资金；并发或重复候选在锁后跳过，某单失败只回滚该单且不阻塞后续游标。调度事务内不调用供应商，test profile 关闭自动触发但保留手动任务入口。实现复用 V4/V5，无新迁移；真实 MySQL 8.0.44 已验证索引、版本、历史和精确解冻。

P3-006 已实现 `message` 模块的接收、保护和去重纵向切片。`message.api.SmsMessageReceiver` 只暴露规范化消息命令和安全结果，P3-007 另复用其公开 `SensitiveTextProtector` 保护完整号码；`application` 先在事务外解析号码目标、计算稳定去重键，并通过 `SensitiveTextCipher` 完成 AES-256-GCM 加密和带密钥摘要，再进入短事务；`domain` 精确映射 V5 `sms_message` 并只保存固定脱敏摘要和密文；`infrastructure` 使用 JDBC 连接号码、订单和供应商并对号码行加锁，JPA `saveAndFlush` 让唯一键竞争在事务内显式失败。处理事务调用 `order.api.OrderMessageCompletion`，按用户锁→订单锁→号码锁重查，原子提交消息、`WAITING_MESSAGE → MESSAGE_RECEIVED → COMPLETED` 历史和幂等扣款；相同外部消息重复或并发到达只处理一次，冲突重放和资金失败整体回滚。加密能力默认关闭，只有显式提供环境密钥后才注册接收入口；没有 HTTP 接口或事务内供应商调用，也未新增 Flyway。

P3-007 的完整流程编排位于 `provider.internal.application`，使依赖保持单向 `provider → message.api/order.api`；P8-002 已移除其 Mock/Profile 硬绑定。`SmsProviderRegistry` 通过 Spring 唯一候选或显式 `@Primary` 选择适配器，零个或歧义候选失败关闭；`ProviderRegistrationService` 仅允许 dev/test Mock 自动注册，真实适配器必须匹配 V3 中 `ACTIVE` 的 HTTP_API 记录。`SmsOrderFlowService` 故意不使用 `@Transactional`：先由 `ProviderFlowTransaction.prepare` 在 `REQUIRES_NEW` 中锁定用户/订单并建立稳定尝试，再在事务外申请；返回后进入新短事务保存尝试结果与号码保护字段，然后按适配器能力在事务外选择独立状态查询和消息拉取，最后把消息交给 `SmsMessageReceiver`。读取异常和结果未知不在长事务中等待；不可重试失败短事务写 `FAILED` 并解冻。通用调度使用 `apistation.provider.flow`，dev 默认启用、prod 默认关闭，Mock 本身仍只存在于 dev/test。

并发保存申请结果时，短事务在订单锁后依次锁供应商尝试和号码并重查。若晚到线程看到订单已终态且申请已 SUCCESS，仅当供应商、外部申请 ID 和号码 HMAC 与已持久化号码一致时作为幂等重放返回；不允许把成功申请降级为失败，也不允许冲突结果覆盖现有号码。这一规则封闭了“另一个线程已拉取短信并完成订单”与“当前线程刚返回相同申请结果”之间的窗口。

P8-005 至 P8-007 已在上述边界内注册真实鲁班适配器并补齐释放/对账。鲁班声明取消和轮询能力但不声明独立状态查询；取号只消费尝试中锁定的 `service_id`、成本和币种快照。订单取消/到期仍先提交本地终态和精确解冻，独立释放任务再以短事务把号码从 `ACTIVE` 抢占为 `RELEASE_REQUESTING`，事务外调用上游，最后以新短事务写明确成功、明确失败或结果未知。崩溃/结果未知状态不回到自动扫描，只由 ADMIN 受控对账入口读取。完整 Mock 测试矩阵见 [P3_MOCK_FLOW_TEST_MATRIX.md](./docs/testing/P3_MOCK_FLOW_TEST_MATRIX.md)。

P4-001 已在 `provider.internal.infrastructure` 建立生产凭据装配边界，但没有实现具体供应商适配器。`ProviderCredentialProperties` 只保存启用状态、供应商编码、活动/上一版本和秘密环境变量引用；引用被限制为供应商自己的 `APISTATION_PROVIDER_SECRET_<CODE>_*` 命名空间。`ProviderCredentialConfiguration` 同时受 `prod` profile 和显式 enabled 条件保护：禁用或 dev/test 时不注册 `ProviderCredentialVault`，启用时在 bean 创建阶段解析并验证两个配置槽，缺失或非法即终止启动。

当前真实秘密不经过 Spring 配置绑定：`SystemEnvironmentProviderSecretResolver` 只使用 `System.getenv` 读取当前进程环境，拒绝与数据库、Redis、短信保护密钥复用，也不把 V3 `credential_ciphertext` 或 `config_json` 当作隐式降级来源。`ProviderCredentialVault` 每次使用都重新解析指定版本，把秘密转换为短生命周期 `char[]`，只在同步回调内暴露，并由 `try-with-resources` 在成功或异常路径清零；所有属性、引用、容器、解析结果和异常诊断都隐藏秘密及引用名。活动版本服务新请求，上一版本只能显式按版本读取，形成不依赖具体供应商字段的最小轮换能力。该能力位于 provider 内部，不改变 `SmsProvider` 公开契约、顶层依赖方向、数据库或 HTTP API。

P8-003 在 `provider.internal.infrastructure` 增加鲁班的受限 HTTP Client。prod 条件装配只有在鲁班和凭据显式启用、供应商编码为 `LUBAN`、运营确认的币种与号码有效期均存在时才成立；生产基址是不可配置的 `https://lubansms.com/v2/api/`，端点枚举封闭为七个已冻结路径，并拒绝重定向。响应先按配置上限有界读取，再以对象根、重复键、尾随内容、嵌套深度、数字和字符串长度约束解析；异常不携带 URI、查询串、上游正文或根异常。只读超时可受控重试，`getNumber/setStatus` 出现传输或响应不确定性则映射 `OUTCOME_UNKNOWN/RECONCILE_FIRST`。本地测试构造器只允许 loopback HTTP，不形成生产动态 URL 入口。

P8-004 复用 V3 `provider_product_mapping` 建立单供应商精确路由。JPA 只读取按供应商/SKU 筛选的活动映射；除 Mock 外，解析器要求结果恰好一条，零条或多条在事务内回滚准备并由外层流程把订单明确标为商品不支持、原子解冻。V11 为尝试增加上游商品编码、四位成本和币种快照，并登记固定 LUBAN 供应商；新尝试同时持有映射 ID和三个值快照，映射之后的停用、同步或变价不影响既有订单。`LubanCatalogService` 只解析 `countries/List` 候选，分页必须由显式空页终止且有最大页数，重复标识、金额无法无损落入 DECIMAL(19,4) 或未知结构均失败关闭；目录不会自动覆盖本地主数据或静默改写映射。

P8-005/P8-006 的 `LubanSmsProvider` 把 `getNumber/getSms/setStatus` 隔离在统一供应商端口后。副作用请求没有客户端幂等键：传输或响应不确定性只能进入 `OUTCOME_UNKNOWN/RECONCILE_FIRST`，不由调度器重放。上游只返回验证码，因此稳定消息 ID 使用供应商、外部申请引用和验证码摘要组合，明文不进入 ID；首次观测时间使用有界进程缓存，跨重启的最终去重由 V5 唯一约束和 P3 原子接收承担。

P8-007 的人工对账由 `ProviderReconciliationQueryService` 合并两个端口：JDBC 只读取 `RELEASE_REQUESTING/RELEASE_OUTCOME_UNKNOWN/RELEASE_FAILED` 本地事实，鲁班历史读取器只保留状态、四位成本、是否存在验证码等受控字段。两侧原始 `request_id` 仅在 provider 内部用 APIKEY 执行 HMAC-SHA256 后丢弃，Web DTO 不含订单、号码、验证码或原始外部引用；ADMIN Controller 依赖 `auth.api.OperationAuditWriter` 写受控读取审计，未跨模块访问 auth 内部实现。

P8-008 的健康贡献项同样位于 provider infrastructure：只读 `getBalance` 校验字符串金额，30 秒缓存避免每次 Actuator 探针都访问上游，详情只含固定 `LUBAN`；成功/失败进入低基数供应商调用指标及既有连续失败告警。健康、适配器、历史读取和 HMAC 仅在 prod 且鲁班显式启用时装配，凭据容器还有独立开关；流程和释放调度再各自显式开启，形成分层生产开关。

首个真实适配目标已在 P8 固定为鲁班，不再等待网页初始化决定协议；网页仍不能提供任意供应商 URL、DTO、SDK 或动态脚本。适配器已经完成本地注册、契约与流程测试，但生产流程默认关闭，V11 真实隔离 MySQL 和授权供应商最低费用联调仍是 P8-008 外部门禁。若未来增加网页凭据来源，应新增受 `ProviderCredentialVault` 控制的解析实现：V3 只保存带版本认证密文或部署平台 Secret Manager 引用，独立供应商主密钥由环境变量/KMS 注入；初始化流程仍需管理员重新认证、CSRF、审计和 `no-store`，且不得修改已执行的 V3。

`openapi` 模块已完成 P6-001 至 P6-010 的客户端管理、请求签名、IP 白名单、商品查询、订单创建/详情/取消、短信查询、余额查询、Redis 限流、调用日志、客户规范和回归矩阵纵向切片。`domain` 映射 V6 `api_client`、`api_request_log`、JSON 白名单及 V9 Secret 保护列，以 `@Version` 维护并发重置/禁用/白名单修改，并提供地址值对象、JSON codec、nonce 和调用日志仓储端口；`application` 在事务外生成凭据和加密材料，管理写入使用短事务与审计，认证拆成客户端只读快照、事务外验签/IP 判定和 nonce 条件写入，同时提供窄限流端口和独立事务调用日志服务；`infrastructure` 提供 JPA/Hibernate JSON 查询、CSPRNG 签发、AES-256-GCM、JDBC 防重放、定时清理、Redis Lua 限流、JPA 日志适配器、独立安全链及 Springdoc 客户分组；`web` 提供 `/api/api-clients` 网站自助入口和 `/open-api/v1` 下的 ping、商品、订单、短信与钱包 Controller。开放业务只依赖 product/order/message/wallet 的窄 `api` 契约；公开响应使用字段白名单，不含内部 ID、版本、供应商、号码、密文或摘要。生产下单只创建并冻结到 `CREATED`，查询与取消也不访问供应商。

API Client 的创建、Secret 重置、停用和 IP 白名单修改属于网站高风险写操作。`openapi.web` 只依赖 `auth.api.CurrentPasswordVerifier` 窄契约，在生成凭据或进入管理事务前逐次重新认证当前用户；认证实现和密码哈希仍封装在 `auth.internal`。当前密码只存在于 write-only Web 请求和校验调用栈，不进入 application command、审计、响应或对象字符串；会话、CSRF、所有权和乐观锁仍是独立且同时生效的边界。

每个新 Secret 同时产生委托式 BCrypt 验证值与 V9 带版本认证密文。密文使用随机 12 字节 IV、128 位 GCM Tag，AAD 绑定载荷版本、用户 ID、Client ID 和主密钥版本；生产只在显式启用且活动密钥/版本合法时注册，支持活动/上一版本解密窗口，并拒绝复用数据库、Redis、短信保护或供应商秘密。响应 DTO、审计白名单、日志和对象字符串均不暴露 Secret、哈希或密文。V9 可空列兼容 V6 旧行，认证读取明确拒绝缺少密文/版本的旧客户端并要求重置。

开放 API 使用高优先级、只匹配 `/open-api/**` 的无状态安全链和 `NullSecurityContextRepository`，不会读取网站 `JSESSIONID`。`AS-HMAC-SHA256-V1` 规范串逐行覆盖算法、全大写方法、原始编码路径、排序后的 RFC 3986 查询、正文 SHA-256、epoch 秒、nonce 和 Client ID；五个签名头必须单值，Secret 在客户端只读事务结束后按版本解密，HMAC 在事务外计算并恒定时间比较，派生字节和字符随后清零。默认时间窗为前后 5 分钟、正文上限 1 MiB，外部失败响应不区分客户端不存在、状态、密钥版本、签名或重放原因。

IP 白名单以 V6 JSON 字符串数组保存最多 64 个规范单地址/CIDR；空值和空数组为向后兼容而允许全部。地址值对象拒绝 DNS、区域 ID、IPv4 映射 IPv6、含主机位或 `/0` 网段及含糊格式，使用地址字节和前缀位匹配。网站修改要求本人、会话、CSRF、当前版本和原因，成功 JSON/版本与只含条目数的脱敏审计同事务；DISABLED/到期客户端可维护但不改变状态。认证在验签后、nonce 条件写入前只检查 Servlet `remoteAddr`，因此拒绝 IP 不占 nonce；应用不读取 `X-Forwarded-For`/`Forwarded`。反向代理环境要由受控容器可靠改写远端地址，或在部署前另行实现受信代理链。

防重放不增加迁移：JDBC 适配器复用 V6 `biz_idempotency_record`，以固定 scope、Client ID owner 和 nonce 组成既有唯一键，`INSERT … SELECT api_client` 在同一短事务复查客户端 ID、用户、版本、ACTIVE/到期和 V9 材料，只持久化规范请求 SHA-256。nonce 提交后另开短事务更新 `last_used_at`，避免 MySQL 共享锁等待期间升级排他锁形成死锁；15 分钟后由独立每分钟批处理按过期索引清理，认证请求本身不做清理。数据库故障返回统一 503，日志仅记录固定失败类别。

其他模块仍只能通过明确的公开契约参与开放业务；当前 Principal 只包含客户端主键、用户 ID、Client ID 和已验证客户端快照中的每分钟限额，不包含 Secret 或白名单。P6-004 商品查询使用 `product.api.SellableProductReader`，P6-005 创建订单使用 `product.api.ProductSkuIdentityReader` 和 `order.api.CustomerOrderCreator`，P6-006 详情/短信使用 `order.api.CustomerOrderReader` 与 `message.api.CustomerSmsMessageReader`，P6-007 取消/余额使用 `order.api.CustomerOrderCanceller` 与 `wallet.api.CustomerWalletBalanceReader`；均不依赖其他模块的 Web DTO、internal 实体或仓储，也不把隐藏 ID 带回 HTTP。所有权从查询或命令按 Principal 用户 ID 下推，其他用户资源按不存在处理；网站 Session、可逆密钥材料和开放 API 基础设施类型不得扩散到 order/message/wallet。

P6-006 的消息读取边界把持久化和明文处理分离。V10 在 `sms_number`/`sms_message` 增加号码、正文和验证码密钥版本，既有 V5 行默认 `v1`；新写密文为 `v2:` AES-256-GCM，AAD 绑定载荷版本与密钥版本，保护器可按显式版本读取活动/上一密钥和旧 `v1:` 载荷。JDBC 查询只在短只读事务内按用户/订单加载密文快照，按 `received_at ASC, id ASC` 排序；应用服务在事务提交后解密为仅含正文、可空验证码和接收时间的公开视图。未知密钥版本、认证失败或保护器未启用均失败关闭为 503，不回退明文、Base64 伪密文或直接暴露持久化对象。订单、资金、消息和供应商业务数据在查询前后不变，认证 nonce/`last_used_at` 仍由既有安全链独立处理。

P6-007 的取消入口不接收数据库 `version`。`OrderCancellationService` 同时实现网站命令与公开 `CustomerOrderCanceller`：两者共享同一执行路径，固定用户行锁→本人订单悲观锁→锁后状态/版本重查；公开命令以锁定行当前版本调用领域状态机。`CREATED`、`ALLOCATING`、`NUMBER_ALLOCATED`、`WAITING_MESSAGE` 首次取消在同一事务写一条用户历史并由 `OrderFunds.unfreeze` 精确释放冻结资金，已取消只返回资源重放结果；并发双取消和取消/短信完成竞争沿相同锁顺序，只有一次 `UNFREEZE` 或 `DEBIT` 消费冻结额。`CustomerWalletBalanceQueryService` 复用 `WalletBalanceReader` 只读既有本人单币种账户，不隐式开户；HTTP 只返回币种和可用/冻结/总额四位小数字符串。两条路径无供应商 I/O、迁移或新生产配置。

P6-008 的 `OpenApiTrafficFilter` 位于签名过滤器之后：只有已经完成客户端材料读取、事务外验签、来源 IP 判定、V6 nonce 保留和 Principal 建立的请求才进入限流。`RedisApiRateLimiter` 对客户端主键的版本化 Redis 键执行 Lua 原子 `INCR`，首次计数设置 60 秒 TTL，并返回计数与剩余 TTL；超限请求已消费 nonce，返回 429 和限流响应头，Redis 异常失败关闭为 503，不用进程内或数据库计数降级。Redis 中只有可过期流量计数，不保存订单、资金、请求载荷或审计事实。

同一过滤器在响应完成后组装脱敏日志命令，`OpenApiRequestLogService` 以独立 `REQUIRES_NEW` 短事务追加 V6 `api_request_log`；持久化故障被隔离，不会回滚已经提交的业务或改变响应。业务码由统一 `ApiResponse` 观察器传递，直接产生的 429/503 显式标记；路径优先使用 Spring MVC 路由模板，未匹配路径归一为固定占位，避免资源 ID 落库。日志只记录内部随机 trace、请求关联 ID、客户端/用户 ID、方法、模板路径、Servlet 远端地址、状态、业务码、成功标志、耗时和规范请求 SHA-256，不保存签名头、Secret/密文/哈希、Authorization、查询/正文、响应、业务幂等键、号码、短信、验证码或供应商异常。

P6-009 通过 `GroupedOpenApi` 建立 `customer-v1` 客户契约，只匹配 `/open-api/v1/**` 的 8 个实际业务操作。Controller 和公开请求/响应 DTO 持有贴近业务实现的 operationId、参数与 schema 注解；集中 customizer 负责五个签名请求头的同一 AND 安全要求、公共错误、429/503 和限流响应头，并把响应媒体类型固定为 JSON。Client Secret 不属于 HTTP 传输头或 OpenAPI security scheme，不能进入 Swagger UI；生成规范由自动化测试递归检查公开字段和禁用状态，避免数据库 ID、版本、密文、摘要、号码或供应商字段漂移到客户契约。

JDK 21 单文件示例位于生产包之外，只从当前进程环境读取 Client ID/Secret，在本地内存计算动态时间戳、随机 nonce、正文 SHA-256 和 HMAC 后发送 GET/JSON POST；示例不打印规范串、签名或凭据，并通过测试与生产 `OpenApiRequestCanonicalizer` 对照重复键、字面 `+`、UTF-8 和 RFC 3986 编码边界。`OPENAPI_ENABLED` 只控制 Springdoc JSON/UI 暴露，不注册或放宽业务安全链；生产调用仍完全经过签名、IP、nonce 和限流。

P6-010 把阶段 6 的架构风险固定映射到常规 H2/单元测试、8 个真实 MySQL 门禁和 1 个真实 Redis 门禁，入口为 `docs/openapi/REGRESSION_MATRIX.md`。认证回归逐项证明五个签名头必须单值且严格合法，认证前拒绝不占 nonce；正确验签后，MVC 的 400/405/415 仍使用统一公共错误码并已消费 nonce。该矩阵不引入聚合运行时代码、第二套签名器或测试专用生产分支，后续开放 API 变化应更新对应风险证据而不是复制业务实现。

`risk` 模块已完成 P7-001 频率风控和 P7-002 黑名单/事件处置纵向切片。`api` 提供规则作用域/状态/风险级别、拒绝类型、稳定错误码、脱敏请求上下文、判定结果及 `RiskRequestGuard` 窄契约；`domain` 精确映射 V7 `risk_rule`/`risk_event`，RATE_LIMIT 与 BLACKLIST 分别使用独立 JSON 条件 codec，规则状态使用乐观版本，事件支持 OPEN→HANDLED/IGNORED；`application` 负责两类规则管理/查询、目标规范化和 SHA-256、Spring `PathPattern` 编译、短只读事务快照、事务外计数、独立短事务事件写入、事件行锁处置及失败关闭；`infrastructure` 提供 JPA Specification、悲观锁查询、Jackson codec、Redis Lua 固定窗口和条件装配；`web` 提供 ADMIN 两类规则管理、事件分页和处置接口。risk 只通过 `auth.api` 使用当前用户和审计契约，不访问 `auth.internal`；openapi 和 auth 安全链只依赖 risk 的公开契约或通用过滤器扩展点，顶层模块无环。

活动黑名单先于频率规则按优先级与主键稳定加载，方法和路径匹配后按 GLOBAL、USER、IP 或 API_CLIENT 选择主体；缺失对应身份时跳过该作用域。USER/API_CLIENT 规范为正整数，IP 规范为确定的 IPv4/IPv6 表示，随后与作用域拼接执行 SHA-256；原始黑名单目标不进入规则 JSON、管理响应或审计。频率摘要同时用于版本化 Redis 键和 V7 `subject_value`。Lua 原子 `INCR` 并只在首次计数时设置 1–3600 秒 TTL；Redis 保存的是可丢弃、自动过期的流量计数，不是规则、风险事件、订单或资金事实。规则读取事务在 Redis 前结束；拒绝事件通过 `REQUIRES_NEW` 成功落库后才返回 403/429，数据库、Redis 或事件失败统一 503，不使用本地内存或数据库热点计数降级。

网站风控由 risk 实现 `AuthenticatedRequestFilterProvider`，auth 在 `AuthenticatedUserSessionFilter` 后接入，使已登录主体先刷新状态/角色，匿名注册和登录仍可由 IP/GLOBAL 规则保护。OpenAPI 风控过滤器位于 P6-008 `OpenApiTrafficFilter` 之后，因此请求已经完成签名、IP、nonce、Principal 和每 Client 基础限流；风险 403/429/503 业务码仍被外层调用日志观察。两条链共用 `RiskRequestGuard`，但 P6-008 Client 固定限额与 P7 组合规则保持独立，不能互相替代。

V7 事件详情只允许规则码、作用域、配置方法/路径模板、阈值、窗口、观测计数、重试秒数和可选请求 ID；不保存实际资源路径、查询、正文、签名、Secret、号码、短信、验证码或供应商异常。黑名单返回 403 与 `X-Risk-Event-Id`，频率限制另带 `Retry-After`。OPEN 事件处置按事件行执行 `PESSIMISTIC_WRITE`，锁后重查后只允许进入一个终态，并在同一短事务写入操作人、时间、备注和成功审计；失败审计沿用独立尽力记录。规则解除通过乐观版本停用，历史事件不删除；`/admin-api/risk/**` 排除自身运行时判定，保留恢复通道。来源地址仍只信任 Servlet `remoteAddr`，不读取转发头；受信代理链、滑动窗口/令牌桶、指标和告警留给后续 P7 任务。P7-001/P7-002 均复用 V7，无新 Flyway。

`common` 模块当前提供：

- `common.api.response`：统一 `ApiResponse` 和参数错误明细。
- `common.api.error`：跨模块可实现的 `ErrorCode`、公共错误码和 `BusinessException`。
- `common.api.observability`：跨模块低基数 `OperationalMetrics` 窄契约；业务模块只传稳定分类和时长，不接触 Micrometer 注册表。
- `common.api.alerting`：固定告警目录、级别、触发/恢复通知值对象和可替换 `AlertNotifier` 端口；通知模型不接受任意标签或正文。
- `common.internal.observability`：Micrometer 实现统一登记订单创建/终态/资金、供应商调用、号码分配、短信到达、OpenAPI 结果、风控拒绝/不可用和批任务处理量。
- `common.internal.alerting`：按固定周期直接采样 MeterRegistry 和 Boot `db`/`redis` 健康贡献项，使用窗口、恢复和冷却状态机输出专用告警指标；生产默认启用，dev/test 默认关闭。
- `common.internal.web`：全局 MVC 异常处理和请求关联标识过滤器；其他模块不得直接依赖。

可观测性是旁路诊断能力，不是业务事实源。实现端对枚举和稳定代码执行白名单/格式归一，拒绝把用户、Client、IP、requestId、订单/交易号、号码、短信、凭据、签名、nonce、实际路径或原始异常变成标签，并隔离所有指标写入异常。告警器只消费健康状态与指标增量，不解析日志、不查询或复制 V6/V7/订单/资金数据库事实；首次业务指标采样只建立累计基线。单实例并发采样通过非阻塞互斥去重，活动状态只产生一次触发与一次恢复，恢复后的重触发受冷却控制；采样或通知异常只进入固定标签的内部失败指标。

在未选择外部通知平台时，默认 `AlertNotifier` 以 `apistation.alert.notifications` 记录触发/恢复，并用 `apistation.alert.active` 保存进程内活动状态。部署方可以提供唯一替代 Bean 对接受控平台，但契约只允许固定告警码、级别、数值、阈值和时长，不能把业务标识、实际路径或原始异常扩散到通知。框架内置 HTTP/JVM/HikariCP 指标、自定义业务指标和告警指标统一通过受 ADMIN 保护的 Actuator `metrics` 端点诊断；`health`/`info` 仍是受限匿名端点，其他敏感 Actuator 能力不暴露。生产控制台使用 Boot 结构化 JSON 并由 MDC 关联 `requestId`，但指标、告警、V6 调用日志、V7 风险事件、操作审计、订单历史和资金流水继续保持独立事实边界。

数据库备份与恢复属于部署运维边界，不进入任一业务模块，也不把 dump、清单或演练结果写回业务表。`ops/database` 通过 MySQL 8 原生逻辑工具读取同一 InnoDB 一致性快照；v2 清单只保存文件完整性、HMAC-SHA256 认证标签和 schema 计数，不复制订单、资金、V6/V7 或审计事实。清单认证密钥独立于数据库密码并只由当前进程环境注入；恢复验证 HMAC、大小和 SHA-256 后复用同一禁止替换的 SQL 句柄。目标 schema 的表/视图、例程、事件或触发器任一存在即拒绝，恢复后再比较 Flyway、表/列/索引/约束及非表对象计数，并由演练比对全表行数、关键引用、金额和密文后以只读数据源启动同一应用。

`ops/deployment` 是与平台无关的发布控制边界：受信构建流程提供完整 JAR SHA-256，脚本将不可覆盖的 release manifest 和制品放在仓库外，晋级/回滚只验证并原子更新 `deployment-state.json`，不接触业务数据库或 Secret 值。生产晋级/回滚必须先由平台在独立候选槽启动应用并通过不暴露组件详情的 loopback health/readiness；灰度路由、连接排空、进程生命周期、HTTPS/反向代理和具体服务编排由部署平台适配器负责。数据库只允许 Flyway 向前迁移，P7-008 不新增迁移；应用回滚不能自动降级数据库结构，未知结果按备份/事故流程处理。KMS/Secret Manager、不可变介质和具体部署平台协议保持未确定的可替换边界。

`ops/release` 是只读的上线验收编排边界，不进入业务模块，也不生成第二套功能、权限、资金、指标、告警、备份或部署事实。Source 模式检查源码/配置/Flyway/测试与运维入口，Final 模式只追加最终可执行 JAR 内容与 SHA-256、Surefire 聚合和既有敏感数据扫描；固定白名单报告位于 `target/release-acceptance`，不包含绝对路径、业务/请求标识、凭据或原始异常。项目内检查通过只产生软件候选 `ACCEPTED`，生产切换固定为 `NOT_AUTHORIZED`；外部平台、Secret、账号、拓扑、通知/日志落点、制品证明和真实供应商资料不能由本地门禁猜测或自我证明。

P7-007 安全检查属于测试/运维证据边界：`ops/security` 扫描生产源码/配置、运维脚本、编译类、JAR、Surefire/性能/上线验收报告和日志，只报告规则与相对位置而不输出匹配正文；其结果不写入业务表，也不替代运行时认证、审计、指标或告警。完整风险映射见 `docs/security/P7-007_SECURITY_CHECKLIST.md`。

性能验证同样属于测试/运维边界，不进入生产业务模块，也不新增指标、日志或数据库事实。`src/test/.../performance` 提供负载配置、并发执行、吞吐/分位延迟/错误率/测试 JVM CPU 与峰值堆聚合和固定白名单报告契约；MySQL 门禁只启动连接随机隔离库的真实 Servlet 应用，Redis 门禁直接调用现有 OpenAPI/风控基础设施实现。场景断言以数据库资金/订单事实和 Redis 原子计数为准，报告不保存业务标识或原始异常。该基线只用于相同环境的回归比较，独立 MySQL/Redis 服务端资源以及生产容量、拓扑、路由和调优仍需部署环境验证。

## 每个模块的固定结构

```text
module
├─ api
└─ internal
   ├─ application
   ├─ domain
   ├─ infrastructure
   └─ web
```

- `api`：其他模块可以依赖的命令、查询、事件和接口契约。
- `internal.application`：业务用例编排和事务边界。
- `internal.domain`：实体、值对象、领域服务和状态规则。
- `internal.infrastructure`：JPA、Redis、外部 HTTP 和配置实现。
- `internal.web`：Controller、请求 DTO、响应 DTO 和参数转换。

## 依赖规则

1. 其他模块只能依赖目标模块的 `api`，禁止依赖目标模块的 `internal`。
2. `api` 不得引用任何 `internal` 类型。
3. `domain` 不得依赖 `application`、`infrastructure` 或 `web`。
4. `application` 不得依赖 `infrastructure` 或 `web`。
5. `infrastructure` 不得依赖 `web`。
6. `web` 通过 `application` 调用业务，不直接访问 `domain` 或 `infrastructure`。
7. 顶层模块之间不得形成循环依赖。
8. `provider.api` 只能依赖 JDK、本包和 `common.api`，禁止引入 Spring、JSON 载体或供应商 SDK。

架构检查随 Maven 测试自动执行：

```powershell
.\mvnw.cmd test
```
