import { createReadStream, existsSync, statSync } from "node:fs";
import { createServer } from "node:http";
import { extname, resolve, sep } from "node:path";

const options = new Map();
for (let index = 2; index < process.argv.length; index += 1) {
  const key = process.argv[index];
  if (!key.startsWith("--")) continue;
  const next = process.argv[index + 1];
  options.set(key, next && !next.startsWith("--") ? next : true);
}

const port = Number(options.get("--port") ?? 8089);
const apiOnly = options.has("--api-only");
const staticRoot = apiOnly
  ? null
  : resolve(process.cwd(), String(options.get("--static-dir") ?? "dist"));
const NOW = "2026-08-05T12:00:00";
const CSRF_TOKEN = "e2e-csrf-token";
const SESSION_COOKIE = "E2E_SESSION";
const USER_PASSWORD = "Example-Only-Password-42!";
const ADMIN_PASSWORD = "Example-Only-Admin-Password-42!";

let state;

function page(items, url) {
  const pageNumber = url.searchParams.get("page") ?? "0";
  const size = url.searchParams.get("size") ?? "20";
  return {
    items,
    page: pageNumber,
    size,
    totalElements: String(items.length),
    totalPages: items.length ? "1" : "0",
  };
}

function walletAccount(overrides = {}) {
  return {
    id: "90071992547409931",
    userId: "90071992547400001",
    currency: "CNY",
    availableBalance: "100.0000",
    frozenBalance: "0.0000",
    status: "ACTIVE",
    version: "0",
    createdAt: NOW,
    updatedAt: NOW,
    ...overrides,
  };
}

function baseOrder(overrides = {}) {
  return {
    id: "90071992547409941",
    orderNo: "SO-E2E-001",
    userId: "90071992547400001",
    productSkuId: "90071992547409921",
    countryCode: "CN",
    serviceCode: "FIXTURE",
    skuName: "E2E 合成商品",
    salePrice: "1.2500",
    currency: "CNY",
    status: "CREATED",
    allocatedAt: null,
    messageReceivedAt: null,
    completedAt: null,
    cancelledAt: null,
    expiresAt: "2026-08-05T12:20:00",
    version: "0",
    createdAt: NOW,
    updatedAt: NOW,
    ...overrides,
  };
}

function resetState() {
  const country = {
    id: "90071992547409911",
    countryCode: "CN",
    dialCode: "+86",
    nameCn: "合成测试国家",
    nameEn: "Synthetic Country",
    iconUrl: null,
    sortNo: "10",
    status: "ACTIVE",
    version: "0",
    createdAt: NOW,
    updatedAt: NOW,
  };
  const service = {
    id: "90071992547409912",
    serviceCode: "FIXTURE",
    serviceName: "合成测试服务",
    platformName: "Fixture",
    description: "仅用于隔离浏览器验收",
    iconUrl: null,
    sortNo: "10",
    status: "ACTIVE",
    version: "0",
    createdAt: NOW,
    updatedAt: NOW,
  };
  const sku = {
    id: "90071992547409921",
    skuCode: "FIXTURE_SKU",
    countryId: country.id,
    countryCode: country.countryCode,
    countryName: country.nameCn,
    serviceId: service.id,
    serviceCode: service.serviceCode,
    serviceName: service.serviceName,
    operatorCode: "DEFAULT",
    salePrice: "1.2500",
    currency: "CNY",
    validitySeconds: "1200",
    dailyLimitPerUser: "5",
    sortNo: "10",
    status: "ACTIVE",
    version: "0",
    createdAt: NOW,
    updatedAt: NOW,
  };
  state = {
    users: new Map([
      [
        "e2e_user",
        {
          id: "90071992547400001",
          username: "e2e_user",
          nickname: "合成用户",
          roles: ["USER"],
          password: USER_PASSWORD,
        },
      ],
      [
        "e2e_admin",
        {
          id: "90071992547400002",
          username: "e2e_admin",
          nickname: "合成管理员",
          roles: ["USER", "ADMIN"],
          password: ADMIN_PASSWORD,
        },
      ],
    ]),
    sessions: new Map(),
    failure: null,
    countries: [country],
    services: [service],
    skus: [sku],
    orders: [],
    orderHistory: [],
    wallets: [walletAccount()],
    recharges: [],
    transactions: [],
    clients: [],
    rateRules: [
      {
        id: "90071992547409951",
        ruleCode: "E2E_RATE_RULE",
        ruleName: "合成限流规则",
        scope: "GLOBAL",
        priority: "100",
        httpMethod: "GET",
        pathPattern: "/api/products",
        limit: "60",
        windowSeconds: "60",
        riskLevel: "MEDIUM",
        status: "ACTIVE",
        version: "0",
        createdAt: NOW,
        updatedAt: NOW,
      },
    ],
    blacklistRules: [],
    riskEvents: [
      {
        eventNo: "RE-E2E-001",
        ruleId: "90071992547409951",
        userId: null,
        apiClientId: null,
        eventType: "RATE_LIMIT",
        riskLevel: "MEDIUM",
        action: "REVIEW",
        subjectType: "GLOBAL",
        subjectHash: "fixture-subject-digest",
        clientIp: null,
        status: "OPEN",
        detailJson: '{"source":"fixture","html":"<script>blocked</script>"}',
        handledBy: null,
        handledAt: null,
        handleRemark: null,
        createdAt: NOW,
        updatedAt: NOW,
      },
    ],
  };
}

resetState();

function sendJson(response, status, success, code, message, data = null, errors = []) {
  response.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
  });
  response.end(
    JSON.stringify({ success, code, message, data, errors, timestamp: NOW }),
  );
}

function ok(response, data = null, status = 200) {
  sendJson(response, status, true, "SUCCESS", "成功", data);
}

function failure(response, status, code, message) {
  sendJson(response, status, false, code, message);
}

function cookies(request) {
  return Object.fromEntries(
    String(request.headers.cookie ?? "")
      .split(";")
      .map((entry) => entry.trim())
      .filter(Boolean)
      .map((entry) => {
        const separator = entry.indexOf("=");
        return separator < 0
          ? [entry, ""]
          : [entry.slice(0, separator), entry.slice(separator + 1)];
      }),
  );
}

function currentUser(request) {
  const sessionId = cookies(request)[SESSION_COOKIE];
  const username = sessionId ? state.sessions.get(sessionId) : null;
  return username ? state.users.get(username) ?? null : null;
}

function publicUser(user) {
  return {
    id: user.id,
    username: user.username,
    nickname: user.nickname,
    roles: user.roles,
  };
}

async function readJson(request) {
  const chunks = [];
  let size = 0;
  for await (const chunk of request) {
    size += chunk.length;
    if (size > 65_536) throw new Error("request-too-large");
    chunks.push(chunk);
  }
  return chunks.length
    ? JSON.parse(Buffer.concat(chunks).toString("utf8"))
    : {};
}

function requireCsrf(request, response, pathname) {
  if (["GET", "HEAD", "OPTIONS"].includes(request.method)) return true;
  if (
    pathname === "/api/auth/login" ||
    pathname === "/api/auth/register" ||
    pathname.startsWith("/api/__e2e/")
  ) {
    return true;
  }
  if (request.headers["x-e2e-csrf"] !== CSRF_TOKEN) {
    failure(response, 403, "CSRF_INVALID", "安全令牌无效");
    return false;
  }
  return true;
}

function requireUser(request, response, pathname) {
  if (
    pathname === "/api/auth/login" ||
    pathname === "/api/auth/register" ||
    pathname === "/api/auth/me" ||
    pathname.startsWith("/api/__e2e/")
  ) {
    return currentUser(request);
  }
  const user = currentUser(request);
  if (!user) failure(response, 401, "AUTH_UNAUTHENTICATED", "请先登录");
  return user;
}

function requireAdmin(user, response) {
  if (!user?.roles.includes("ADMIN")) {
    failure(response, 403, "AUTH_FORBIDDEN", "无权访问管理能力");
    return false;
  }
  return true;
}

function entityById(items, id) {
  return items.find((item) => item.id === id);
}

function clientView(overrides = {}) {
  return {
    id: "90071992547409961",
    clientId: "client_e2e_001",
    clientName: "合成浏览器客户端",
    rateLimitPerMinute: "60",
    status: "ACTIVE",
    lastUsedAt: null,
    expiresAt: null,
    secretRotatedAt: NOW,
    ipWhitelist: [],
    version: "0",
    createdAt: NOW,
    updatedAt: NOW,
    ...overrides,
  };
}

function staticHeaders(extension) {
  const contentTypes = {
    ".html": "text/html; charset=utf-8",
    ".js": "text/javascript; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".svg": "image/svg+xml",
    ".png": "image/png",
    ".ico": "image/x-icon",
  };
  return {
    "Content-Type": contentTypes[extension] ?? "application/octet-stream",
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "same-origin",
    "Content-Security-Policy":
      "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'self'; form-action 'self'",
  };
}

function serveStatic(response, pathname) {
  if (!staticRoot || !existsSync(staticRoot)) {
    failure(response, 404, "E2E_STATIC_MISSING", "静态制品不存在");
    return;
  }
  const requested = pathname === "/" ? "/index.html" : pathname;
  let file = resolve(staticRoot, `.${decodeURIComponent(requested)}`);
  if (
    !file.startsWith(`${staticRoot}${sep}`) ||
    !existsSync(file) ||
    !statSync(file).isFile()
  ) {
    file = resolve(staticRoot, "index.html");
  }
  response.writeHead(200, {
    ...staticHeaders(extname(file).toLowerCase()),
    "Cache-Control": file.endsWith("index.html")
      ? "no-store"
      : "public, max-age=31536000, immutable",
  });
  createReadStream(file).pipe(response);
}

async function authRoutes(request, response, pathname) {
  if (pathname === "/api/auth/register" && request.method === "POST") {
    const body = await readJson(request);
    const username = String(body.username ?? "");
    if (state.users.has(username)) {
      failure(response, 409, "AUTH_USERNAME_EXISTS", "用户名已存在");
      return true;
    }
    const user = {
      id: String(90071992547400010n + BigInt(state.users.size)),
      username,
      nickname: body.nickname ? String(body.nickname) : null,
      roles: ["USER"],
      password: String(body.password ?? ""),
    };
    state.users.set(username, user);
    ok(response, { ...publicUser(user), status: "ACTIVE", createdAt: NOW }, 201);
    return true;
  }
  if (pathname === "/api/auth/login" && request.method === "POST") {
    const body = await readJson(request);
    const user = state.users.get(String(body.username ?? ""));
    if (!user || user.password !== String(body.password ?? "")) {
      failure(response, 401, "AUTH_INVALID_CREDENTIALS", "用户名或密码错误");
      return true;
    }
    const sessionId = `session-${user.username}-${state.sessions.size + 1}`;
    state.sessions.set(sessionId, user.username);
    response.setHeader(
      "Set-Cookie",
      `${SESSION_COOKIE}=${sessionId}; Path=/; HttpOnly; SameSite=Lax`,
    );
    ok(response, publicUser(user));
    return true;
  }
  return false;
}

async function handleAuthenticatedRoutes(request, response, url, user) {
  const pathname = url.pathname;
  if (pathname === "/api/auth/me" && request.method === "GET") {
    ok(response, publicUser(user));
    return true;
  }
  if (pathname === "/api/auth/csrf" && request.method === "GET") {
    ok(response, {
      headerName: "X-E2E-CSRF",
      parameterName: "_csrf",
      token: CSRF_TOKEN,
    });
    return true;
  }
  if (pathname === "/api/auth/logout" && request.method === "POST") {
    const sessionId = cookies(request)[SESSION_COOKIE];
    if (sessionId) state.sessions.delete(sessionId);
    response.setHeader(
      "Set-Cookie",
      `${SESSION_COOKIE}=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0`,
    );
    ok(response);
    return true;
  }
  if (pathname === "/api/auth/password" && request.method === "PUT") {
    const body = await readJson(request);
    if (body.currentPassword !== user.password) {
      failure(response, 400, "AUTH_CURRENT_PASSWORD_INVALID", "当前密码不正确");
      return true;
    }
    user.password = String(body.newPassword ?? "");
    const sessionId = cookies(request)[SESSION_COOKIE];
    if (sessionId) state.sessions.delete(sessionId);
    response.setHeader(
      "Set-Cookie",
      `${SESSION_COOKIE}=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0`,
    );
    ok(response);
    return true;
  }
  return false;
}

async function customerRoutes(request, response, url, user) {
  const pathname = url.pathname;
  if (pathname === "/api/countries" && request.method === "GET") {
    ok(
      response,
      state.countries.map((item) => ({
        id: item.id,
        countryCode: item.countryCode,
        dialCode: item.dialCode,
        nameCn: item.nameCn,
        nameEn: item.nameEn,
        iconUrl: item.iconUrl,
      })),
    );
    return true;
  }
  if (pathname === "/api/services" && request.method === "GET") {
    ok(
      response,
      state.services.map((item) => ({
        id: item.id,
        serviceCode: item.serviceCode,
        serviceName: item.serviceName,
        platformName: item.platformName,
        description: item.description,
        iconUrl: item.iconUrl,
      })),
    );
    return true;
  }
  if (pathname === "/api/products" && request.method === "GET") {
    ok(response, page(state.skus, url));
    return true;
  }
  if (pathname === "/api/orders" && request.method === "POST") {
    const order = baseOrder({
      id: String(90071992547409940n + BigInt(state.orders.length + 1)),
      orderNo: `SO-E2E-${String(state.orders.length + 1).padStart(3, "0")}`,
      userId: user.id,
    });
    state.orders.push(order);
    state.orderHistory.push({
      orderNo: order.orderNo,
      fromStatus: null,
      toStatus: "CREATED",
      reasonCode: "ORDER_CREATED",
      reasonMessage: null,
      operatorType: "USER",
      createdAt: NOW,
    });
    ok(response, order, 201);
    return true;
  }
  if (pathname === "/api/orders" && request.method === "GET") {
    ok(response, page(state.orders.filter((item) => item.userId === user.id), url));
    return true;
  }
  const orderMatch = pathname.match(/^\/api\/orders\/([^/]+)$/);
  if (orderMatch && request.method === "GET") {
    const order = state.orders.find(
      (item) => item.orderNo === decodeURIComponent(orderMatch[1]),
    );
    if (order) ok(response, order);
    else failure(response, 404, "ORDER_NOT_FOUND", "订单不存在");
    return true;
  }
  const historyMatch = pathname.match(/^\/api\/orders\/([^/]+)\/history$/);
  if (historyMatch && request.method === "GET") {
    const orderNo = decodeURIComponent(historyMatch[1]);
    ok(response, {
      ...page(state.orderHistory.filter((item) => item.orderNo === orderNo), url),
      orderNo,
    });
    return true;
  }
  const cancelMatch = pathname.match(/^\/api\/orders\/([^/]+)\/cancel$/);
  if (cancelMatch && request.method === "POST") {
    const order = state.orders.find(
      (item) => item.orderNo === decodeURIComponent(cancelMatch[1]),
    );
    if (!order) {
      failure(response, 404, "ORDER_NOT_FOUND", "订单不存在");
      return true;
    }
    const previous = order.status;
    order.status = "CANCELLED";
    order.cancelledAt = NOW;
    order.version = String(Number(order.version) + 1);
    order.updatedAt = NOW;
    state.orderHistory.push({
      orderNo: order.orderNo,
      fromStatus: previous,
      toStatus: "CANCELLED",
      reasonCode: "USER_CANCELLED",
      reasonMessage: null,
      operatorType: "USER",
      createdAt: NOW,
    });
    ok(response, order);
    return true;
  }
  return false;
}

async function walletRoutes(request, response, url, user) {
  const pathname = url.pathname;
  if (pathname === "/api/wallet/accounts" && request.method === "GET") {
    ok(response, state.wallets.filter((item) => item.userId === user.id));
    return true;
  }
  if (pathname === "/api/wallet/accounts" && request.method === "POST") {
    const body = await readJson(request);
    const existing = state.wallets.find(
      (item) => item.userId === user.id && item.currency === body.currency,
    );
    if (existing) ok(response, existing);
    else {
      const account = walletAccount({
        id: String(90071992547409930n + BigInt(state.wallets.length + 1)),
        userId: user.id,
        currency: String(body.currency),
        availableBalance: "0.0000",
      });
      state.wallets.push(account);
      ok(response, account, 201);
    }
    return true;
  }
  if (pathname === "/api/wallet/recharges" && request.method === "GET") {
    ok(response, page(state.recharges.filter((item) => item.userId === user.id), url));
    return true;
  }
  if (pathname === "/api/wallet/recharges" && request.method === "POST") {
    const body = await readJson(request);
    const account = state.wallets.find(
      (item) => item.userId === user.id && item.currency === body.currency,
    );
    const recharge = {
      id: "90071992547409971",
      rechargeNo: `WR-E2E-${String(state.recharges.length + 1).padStart(3, "0")}`,
      userId: user.id,
      accountId: account.id,
      amount: String(body.amount),
      currency: String(body.currency),
      channel: "TEST",
      externalTradeNo: null,
      idempotencyKey: "fixture-hidden-key",
      status: "PAID",
      paidAt: NOW,
      expiresAt: null,
      remark: "隔离 E2E 测试充值",
      version: "1",
      createdAt: NOW,
      updatedAt: NOW,
    };
    state.recharges.push(recharge);
    state.transactions.push({
      id: "90071992547409972",
      transactionNo: `WT-E2E-${String(state.transactions.length + 1).padStart(3, "0")}`,
      accountId: account.id,
      userId: user.id,
      type: "RECHARGE",
      bizNo: recharge.rechargeNo,
      direction: "IN",
      amount: recharge.amount,
      currency: recharge.currency,
      availableBefore: account.availableBalance,
      availableAfter: "110.0000",
      frozenBefore: account.frozenBalance,
      frozenAfter: account.frozenBalance,
      idempotencyKey: "fixture-hidden-key",
      referenceTransactionNo: null,
      remark: "隔离 E2E 测试充值",
      createdAt: NOW,
    });
    account.availableBalance = "110.0000";
    ok(response, recharge, 201);
    return true;
  }
  if (pathname === "/api/wallet/transactions" && request.method === "GET") {
    ok(response, page(state.transactions.filter((item) => item.userId === user.id), url));
    return true;
  }
  return false;
}

async function apiClientRoutes(request, response, url) {
  const pathname = url.pathname;
  if (pathname === "/api/api-clients" && request.method === "GET") {
    ok(response, page(state.clients, url));
    return true;
  }
  if (pathname === "/api/api-clients" && request.method === "POST") {
    const body = await readJson(request);
    const client = clientView({
      id: String(90071992547409960n + BigInt(state.clients.length + 1)),
      clientId: `client_e2e_${String(state.clients.length + 1).padStart(3, "0")}`,
      clientName: String(body.clientName),
      rateLimitPerMinute: String(body.rateLimitPerMinute ?? 60),
    });
    state.clients.push(client);
    ok(response, { client, clientSecret: "fixture-once-value-42" }, 201);
    return true;
  }
  const detailMatch = pathname.match(/^\/api\/api-clients\/([^/]+)$/);
  if (detailMatch && request.method === "GET") {
    const client = state.clients.find(
      (item) => item.clientId === decodeURIComponent(detailMatch[1]),
    );
    if (client) ok(response, client);
    else failure(response, 404, "API_CLIENT_NOT_FOUND", "客户端不存在");
    return true;
  }
  const actionMatch = pathname.match(
    /^\/api\/api-clients\/([^/]+)\/(ip-whitelist|disable|secret\/reset)$/,
  );
  if (!actionMatch) return false;
  const client = state.clients.find(
    (item) => item.clientId === decodeURIComponent(actionMatch[1]),
  );
  if (!client) {
    failure(response, 404, "API_CLIENT_NOT_FOUND", "客户端不存在");
    return true;
  }
  const body = await readJson(request);
  client.version = String(Number(client.version) + 1);
  client.updatedAt = NOW;
  if (actionMatch[2] === "ip-whitelist") {
    client.ipWhitelist = [...new Set(body.ipWhitelist ?? [])].sort();
    ok(response, client);
  } else if (actionMatch[2] === "disable") {
    client.status = "DISABLED";
    ok(response, client);
  } else {
    client.secretRotatedAt = NOW;
    ok(response, { client, clientSecret: "fixture-rotated-once-value-42" });
  }
  return true;
}

async function adminRoutes(request, response, url, user) {
  const pathname = url.pathname;
  if (pathname === "/admin-api/countries" && request.method === "GET") {
    ok(response, page(state.countries, url));
    return true;
  }
  if (pathname === "/admin-api/countries" && request.method === "POST") {
    const body = await readJson(request);
    const country = {
      id: String(90071992547410000n + BigInt(state.countries.length)),
      countryCode: String(body.countryCode),
      dialCode: body.dialCode ?? null,
      nameCn: String(body.nameCn),
      nameEn: body.nameEn ?? null,
      iconUrl: body.iconUrl ?? null,
      sortNo: String(body.sortNo),
      status: body.status ?? "ACTIVE",
      version: "0",
      createdAt: NOW,
      updatedAt: NOW,
    };
    state.countries.push(country);
    ok(response, country, 201);
    return true;
  }
  const countryMatch = pathname.match(/^\/admin-api\/countries\/([^/]+)$/);
  if (countryMatch && request.method === "GET") {
    const country = entityById(state.countries, countryMatch[1]);
    if (country) ok(response, country);
    else failure(response, 404, "COUNTRY_NOT_FOUND", "国家不存在");
    return true;
  }
  if (countryMatch && request.method === "PUT") {
    const country = entityById(state.countries, countryMatch[1]);
    const body = await readJson(request);
    Object.assign(country, {
      countryCode: String(body.countryCode),
      dialCode: body.dialCode ?? null,
      nameCn: String(body.nameCn),
      nameEn: body.nameEn ?? null,
      iconUrl: body.iconUrl ?? null,
      sortNo: String(body.sortNo),
      version: String(Number(country.version) + 1),
      updatedAt: NOW,
    });
    ok(response, country);
    return true;
  }
  if (pathname === "/admin-api/services" && request.method === "GET") {
    ok(response, page(state.services, url));
    return true;
  }
  if (pathname === "/admin-api/skus" && request.method === "GET") {
    ok(response, page(state.skus, url));
    return true;
  }
  if (pathname === "/admin-api/orders" && request.method === "GET") {
    ok(response, page(state.orders, url));
    return true;
  }
  if (pathname === "/admin-api/wallet/accounts" && request.method === "GET") {
    ok(response, page(state.wallets, url));
    return true;
  }
  if (pathname === "/admin-api/wallet/recharges" && request.method === "GET") {
    ok(response, page(state.recharges, url));
    return true;
  }
  if (pathname === "/admin-api/wallet/transactions" && request.method === "GET") {
    ok(response, page(state.transactions, url));
    return true;
  }
  if (
    pathname === "/admin-api/risk/rate-limit-rules" &&
    request.method === "GET"
  ) {
    ok(response, page(state.rateRules, url));
    return true;
  }
  if (
    pathname === "/admin-api/risk/rate-limit-rules" &&
    request.method === "POST"
  ) {
    const body = await readJson(request);
    const rule = {
      id: String(90071992547410100n + BigInt(state.rateRules.length)),
      ruleCode: String(body.ruleCode),
      ruleName: String(body.ruleName),
      scope: String(body.scope),
      priority: String(body.priority),
      httpMethod: String(body.httpMethod),
      pathPattern: String(body.pathPattern),
      limit: String(body.limit),
      windowSeconds: String(body.windowSeconds),
      riskLevel: body.riskLevel ?? "MEDIUM",
      status: body.status ?? "ACTIVE",
      version: "0",
      createdAt: NOW,
      updatedAt: NOW,
    };
    state.rateRules.push(rule);
    ok(response, rule, 201);
    return true;
  }
  const rateRuleMatch = pathname.match(
    /^\/admin-api\/risk\/rate-limit-rules\/([^/]+)$/,
  );
  if (rateRuleMatch && request.method === "GET") {
    const rule = entityById(state.rateRules, rateRuleMatch[1]);
    if (rule) ok(response, rule);
    else failure(response, 404, "RISK_RULE_NOT_FOUND", "规则不存在");
    return true;
  }
  if (
    pathname === "/admin-api/risk/blacklist-rules" &&
    request.method === "GET"
  ) {
    ok(response, page(state.blacklistRules, url));
    return true;
  }
  if (pathname === "/admin-api/risk/events" && request.method === "GET") {
    ok(response, page(state.riskEvents, url));
    return true;
  }
  const eventMatch = pathname.match(
    /^\/admin-api\/risk\/events\/([^/]+)\/status$/,
  );
  if (eventMatch && request.method === "PATCH") {
    const event = state.riskEvents.find(
      (item) => item.eventNo === decodeURIComponent(eventMatch[1]),
    );
    const body = await readJson(request);
    event.status = body.status;
    event.handleRemark = body.remark;
    event.handledBy = user.id;
    event.handledAt = NOW;
    event.updatedAt = NOW;
    ok(response, event);
    return true;
  }
  if (
    pathname === "/admin-api/audit/operations" &&
    request.method === "GET"
  ) {
    ok(
      response,
      page(
        [
          {
            id: "90071992547410201",
            operatorId: user.id,
            operatorType: "ADMIN",
            module: "RISK",
            operation: "E2E_REVIEW",
            targetType: "RISK_EVENT",
            targetId: "fixture-target",
            result: "SUCCESS",
            detail: { source: "fixture" },
            clientIp: null,
            traceId: null,
            createdAt: NOW,
          },
        ],
        url,
      ),
    );
    return true;
  }
  return false;
}

async function handleApi(request, response, url) {
  const pathname = url.pathname;
  if (pathname === "/api/__e2e/ready" && request.method === "GET") {
    ok(response, { release: !apiOnly });
    return;
  }
  if (pathname === "/api/__e2e/reset" && request.method === "POST") {
    resetState();
    ok(response, { reset: true });
    return;
  }
  if (pathname === "/api/__e2e/fail-next" && request.method === "POST") {
    const body = await readJson(request);
    state.failure = {
      method: String(body.method ?? "GET").toUpperCase(),
      path: String(body.path ?? ""),
      status: Number(body.status ?? 503),
      code: String(body.code ?? "DEPENDENCY_UNAVAILABLE"),
    };
    ok(response, { configured: true });
    return;
  }
  if (
    state.failure &&
    state.failure.method === request.method &&
    state.failure.path === pathname
  ) {
    const injected = state.failure;
    state.failure = null;
    failure(response, injected.status, injected.code, "合成故障响应");
    return;
  }
  if (!requireCsrf(request, response, pathname)) return;
  if (await authRoutes(request, response, pathname)) return;

  const user = requireUser(request, response, pathname);
  if (!user) {
    if (pathname === "/api/auth/me") {
      failure(response, 401, "AUTH_UNAUTHENTICATED", "请先登录");
    }
    return;
  }
  if (await handleAuthenticatedRoutes(request, response, url, user)) return;
  if (pathname.startsWith("/admin-api/") && !requireAdmin(user, response)) return;
  if (await customerRoutes(request, response, url, user)) return;
  if (await walletRoutes(request, response, url, user)) return;
  if (await apiClientRoutes(request, response, url)) return;
  if (pathname.startsWith("/admin-api/")) {
    if (await adminRoutes(request, response, url, user)) return;
  }
  failure(response, 404, "E2E_ROUTE_NOT_FOUND", "隔离测试服务未实现该路径");
}

const server = createServer(async (request, response) => {
  try {
    const url = new URL(request.url ?? "/", `http://127.0.0.1:${port}`);
    if (
      url.pathname.startsWith("/api/") ||
      url.pathname.startsWith("/admin-api/")
    ) {
      await handleApi(request, response, url);
    } else if (apiOnly) {
      failure(response, 404, "E2E_API_ONLY", "仅提供隔离 API");
    } else {
      serveStatic(response, url.pathname);
    }
  } catch {
    if (!response.headersSent) {
      failure(response, 400, "E2E_INVALID_REQUEST", "隔离测试请求无效");
    } else {
      response.end();
    }
  }
});

server.listen(port, "127.0.0.1");

function close() {
  server.close(() => process.exit(0));
}

process.once("SIGINT", close);
process.once("SIGTERM", close);
