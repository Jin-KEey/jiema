import { expect, test, type APIRequestContext, type Page } from "@playwright/test";

const USER_PASSWORD = "Example-Only-Password-42!";
const ADMIN_PASSWORD = "Example-Only-Admin-Password-42!";

async function reset(request: APIRequestContext): Promise<void> {
  const response = await request.post("/api/__e2e/reset");
  expect(response.ok()).toBe(true);
}

async function injectFailure(
  request: APIRequestContext,
  value: { method: string; path: string; status: number; code: string },
): Promise<void> {
  const response = await request.post("/api/__e2e/fail-next", { data: value });
  expect(response.ok()).toBe(true);
}

async function login(
  page: Page,
  username: string,
  password: string,
): Promise<void> {
  await page.goto("/login");
  await page.getByLabel("用户名").fill(username);
  await page.getByLabel("密码", { exact: true }).fill(password);
  await page.getByRole("button", { name: "安全登录" }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("合成");
}

async function accessibilityViolations(page: Page): Promise<string[]> {
  return page.evaluate(() => {
    const violations: string[] = [];
    const visible = (element: Element): element is HTMLElement => {
      if (!(element instanceof HTMLElement)) return false;
      const style = getComputedStyle(element);
      return (
        !element.hidden &&
        style.display !== "none" &&
        style.visibility !== "hidden" &&
        element.getClientRects().length > 0
      );
    };
    const nameOf = (element: HTMLElement): string => {
      if (element.getAttribute("aria-label")?.trim()) return "aria-label";
      if (element.getAttribute("aria-labelledby")?.trim()) return "aria-labelledby";
      if (
        element instanceof HTMLInputElement ||
        element instanceof HTMLSelectElement ||
        element instanceof HTMLTextAreaElement
      ) {
        return Array.from(element.labels ?? [])
          .map((label) => label.textContent?.trim() ?? "")
          .join("");
      }
      return element.textContent?.trim() ?? "";
    };

    if (document.querySelectorAll("main").length !== 1) {
      violations.push("页面必须恰好包含一个 main 地标");
    }
    if (!document.querySelector("h1")) violations.push("页面缺少一级标题");

    const ids = new Set<string>();
    document.querySelectorAll<HTMLElement>("[id]").forEach((element) => {
      if (ids.has(element.id)) violations.push(`重复 id: ${element.id}`);
      ids.add(element.id);
    });

    document
      .querySelectorAll<HTMLElement>("input, select, textarea, button, a[href]")
      .forEach((element) => {
        if (visible(element) && !nameOf(element)) {
          violations.push(`可交互元素缺少名称: ${element.tagName.toLowerCase()}`);
        }
      });

    if (document.documentElement.scrollWidth > document.documentElement.clientWidth + 1) {
      violations.push(
        `页面存在水平溢出: ${document.documentElement.scrollWidth}/${document.documentElement.clientWidth}`,
      );
    }
    return violations;
  });
}

test.beforeEach(async ({ request }) => {
  await reset(request);
});

test("registration, session refresh, password change and logout", async ({ page }) => {
  await page.goto("/register");
  await page.waitForLoadState("networkidle");
  await expect(page.getByRole("heading", { name: "创建账号" })).toBeVisible();
  await page.keyboard.press("Tab");
  await expect(page.getByRole("link", { name: "跳到主要内容" })).toBeFocused();
  await page.keyboard.press("Enter");
  await expect(page.locator("#main-content")).toBeFocused();

  await page.getByLabel("用户名").fill("e2e_new_user");
  await page.getByLabel("昵称 可选").fill("合成新用户");
  await page.getByLabel("密码", { exact: true }).fill(USER_PASSWORD);
  await page.getByLabel("确认密码").fill(USER_PASSWORD);
  await page.getByRole("button", { name: "创建账号" }).click();
  await expect(page).toHaveURL(/\/login\?.*registered=1/);

  await page.getByLabel("密码", { exact: true }).fill(USER_PASSWORD);
  await page.getByRole("button", { name: "安全登录" }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
  await page.reload();
  await expect(page.getByRole("heading", { level: 1 })).toContainText("合成新用户");

  await page.goto("/settings/security");
  const replacement = "Example-Only-Replacement-42!";
  await page.getByLabel("当前密码").fill(USER_PASSWORD);
  await page.getByLabel("新密码", { exact: true }).fill(replacement);
  await page.getByLabel("确认新密码").fill(replacement);
  await page.getByRole("button", { name: "更新并重新登录" }).click();
  await expect(page).toHaveURL(/\/login\?.*passwordChanged=1/);

  await page.getByLabel("用户名").fill("e2e_new_user");
  await page.getByLabel("密码", { exact: true }).fill(replacement);
  await page.getByRole("button", { name: "安全登录" }).click();
  await page.getByRole("button", { name: "退出登录" }).click();
  await expect(page).toHaveURL(/\/login$/);
  expect(await accessibilityViolations(page)).toEqual([]);
});

test("user order, wallet and API Client flows preserve focus and one-time values", async ({ page }) => {
  const requestOrigins = new Set<string>();
  page.on("request", (request) => {
    const url = new URL(request.url());
    if (url.protocol === "http:" || url.protocol === "https:") {
      requestOrigins.add(url.origin);
    }
  });
  await login(page, "e2e_user", USER_PASSWORD);

  await page.goto("/products");
  const orderButton = page.getByRole("button", { name: "立即下单" });
  await orderButton.click();
  const orderDialog = page.getByRole("dialog", { name: /合成测试服务/ });
  await expect(orderDialog).toBeVisible();
  await expect(orderDialog.getByRole("button", { name: "关闭" })).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(orderDialog).toBeHidden();
  await expect(orderButton).toBeFocused();

  await orderButton.click();
  await orderDialog.getByRole("button", { name: "确认并创建订单" }).click();
  await expect(page).toHaveURL(/\/orders\/SO-E2E-001$/);
  await expect(page.getByText("SO-E2E-001", { exact: true })).toBeVisible();
  await page.getByRole("button", { name: "取消订单" }).click();
  const cancelDialog = page.getByRole("dialog", { name: "取消当前订单" });
  await cancelDialog.getByLabel("操作原因").fill("隔离浏览器验收取消");
  await cancelDialog.getByRole("button", { name: "确认取消订单" }).click();
  await expect(page.getByText("已取消", { exact: true }).first()).toBeVisible();

  await page.goto("/wallet/recharges");
  await page.getByRole("button", { name: "创建 TEST 充值" }).click();
  const rechargeDialog = page.getByRole("dialog", { name: "创建 TEST 充值" });
  await rechargeDialog.getByLabel("测试充值金额").fill("10.0000");
  await rechargeDialog.getByRole("button", { name: "创建 TEST 充值" }).click();
  await expect(page.getByText("WR-E2E-001", { exact: true }).first()).toBeVisible();
  await page.goto("/wallet/transactions");
  await expect(page.getByText("WT-E2E-001", { exact: true })).toBeVisible();

  await page.goto("/api-clients");
  await page.getByRole("button", { name: "创建 API Client" }).click();
  const createDialog = page.getByRole("dialog", { name: "创建 API Client" });
  await createDialog.getByLabel("客户端名称").fill("浏览器验收客户端");
  await createDialog.getByLabel("每分钟请求上限").fill("120");
  await createDialog.getByLabel("当前密码").fill(USER_PASSWORD);
  await createDialog.getByRole("button", { name: "创建并查看 Secret" }).click();
  const secretDialog = page.getByRole("dialog", { name: "保存 Client Secret" });
  await expect(secretDialog.getByLabel("Client Secret")).toHaveValue("•".repeat(24));
  await secretDialog.getByRole("button", { name: "显示 Secret" }).click();
  await expect(secretDialog.getByLabel("Client Secret")).toHaveValue(
    "fixture-once-value-42",
  );
  await secretDialog
    .getByRole("button", { name: "我已安全保存并关闭" })
    .click();
  await expect(page.getByText("浏览器验收客户端", { exact: true })).toBeVisible();
  expect([...requestOrigins]).toEqual(["http://127.0.0.1:4173"]);
  expect(await accessibilityViolations(page)).toEqual([]);
});

test("ADMIN writes, conflict recovery, risk handling and read-only audit stay separated", async ({
  page,
  request,
}) => {
  await login(page, "e2e_admin", ADMIN_PASSWORD);
  await page.goto("/admin/catalog/countries");
  await page.getByRole("button", { name: "创建国家或地区" }).click();
  const createDialog = page.getByRole("dialog", { name: "创建国家或地区" });
  await createDialog.getByLabel("国家编码").fill("ZZ");
  await createDialog.getByLabel("中文名称").fill("合成新增国家");
  await createDialog.getByLabel("排序号").fill("20");
  await createDialog.getByRole("button", { name: "确认创建" }).click();
  await expect(page.getByText("ZZ", { exact: true })).toBeVisible();

  const createdRow = page.getByRole("row").filter({ hasText: "合成新增国家" });
  await createdRow.getByRole("button", { name: "编辑" }).click();
  await injectFailure(request, {
    method: "PUT",
    path: "/admin-api/countries/90071992547410001",
    status: 409,
    code: "PRODUCT_COUNTRY_STATE_CONFLICT",
  });
  const editDialog = page.getByRole("dialog", { name: "编辑国家或地区" });
  await editDialog.getByLabel("修改原因").fill("验证并发冲突只回读");
  await editDialog.getByRole("button", { name: "保存修改" }).click();
  await expect(page.getByText("保存结果需要重新确认", { exact: true })).toBeVisible();

  await page.goto("/admin/risk/rate-limits");
  await page.getByRole("button", { name: "创建限流规则" }).click();
  const riskDialog = page.getByRole("dialog", { name: "创建限流规则" });
  await riskDialog.getByLabel("规则编码").fill("E2E_NEW_RATE");
  await riskDialog.getByLabel("规则名称").fill("合成新增限流规则");
  await riskDialog.getByRole("button", { name: "确认创建" }).click();
  await expect(page.getByText("E2E_NEW_RATE", { exact: true }).first()).toBeVisible();

  await page.goto("/admin/risk/events");
  const eventRow = page.getByRole("row").filter({ hasText: "RE-E2E-001" });
  await eventRow.getByRole("button", { name: "详情" }).click();
  await expect(page.locator(".json-detail")).toContainText("<script>blocked</script>");
  expect(await page.locator("script").filter({ hasText: "blocked" }).count()).toBe(0);
  await eventRow.getByRole("button", { name: "处置" }).click();
  const eventDialog = page.getByRole("dialog", { name: "处置风险事件" });
  await eventDialog.getByLabel("目标状态").selectOption("HANDLED");
  await eventDialog.getByLabel("处置备注").fill("隔离浏览器验收处置");
  await eventDialog.getByRole("button", { name: "确认处置" }).click();
  await expect(eventRow).toContainText("已处理");

  await page.goto("/admin/audit/operations");
  await expect(page.getByRole("row").filter({ hasText: "E2E_REVIEW" })).toBeVisible();
  expect(await accessibilityViolations(page)).toEqual([]);
});

test("role denial, 429/503 recovery and mobile navigation fail safely", async ({
  page,
  request,
}) => {
  await login(page, "e2e_user", USER_PASSWORD);
  await page.goto("/admin");
  await expect(page).toHaveURL(/\/forbidden$/);
  const status = await page.evaluate(async () =>
    fetch("/admin-api/countries").then((response) => response.status),
  );
  expect(status).toBe(403);

  await injectFailure(request, {
    method: "GET",
    path: "/api/products",
    status: 429,
    code: "RISK_RATE_LIMIT_EXCEEDED",
  });
  await page.goto("/products");
  await expect(page.getByRole("alert")).toContainText("请求过于频繁");
  await page.getByRole("button", { name: "筛选商品" }).click();
  await expect(page.getByText("合成测试国家 · 合成测试服务")).toBeVisible();

  await injectFailure(request, {
    method: "GET",
    path: "/api/auth/me",
    status: 503,
    code: "DEPENDENCY_UNAVAILABLE",
  });
  await page.reload();
  await expect(page).toHaveURL(/\/service-unavailable/);
  await page.getByRole("button", { name: "重新连接" }).click();
  await expect(page).toHaveURL(/\/products$/);

  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByRole("button", { name: "打开导航" }).click();
  await expect(page.getByRole("navigation", { name: "主导航" })).toBeVisible();
  expect(await accessibilityViolations(page)).toEqual([]);
});

test("release assets keep security headers and performance budgets", async ({
  page,
  request,
}) => {
  const info = await request.get("/api/__e2e/ready");
  const payload = (await info.json()) as { data: { release: boolean } };
  test.skip(!payload.data.release, "生产构建预算只在 e2e:release 中执行");

  const response = await page.goto("/login");
  expect(response?.headers()["content-security-policy"]).toContain("default-src 'self'");
  await login(page, "e2e_user", USER_PASSWORD);
  const metrics = await page.evaluate(() => {
    const resources = performance.getEntriesByType("resource") as PerformanceResourceTiming[];
    const assets = resources.filter((entry) => /\.(?:js|css)(?:\?|$)/.test(entry.name));
    const navigation = performance.getEntriesByType("navigation")[0] as PerformanceNavigationTiming;
    return {
      totalAssetBytes: assets.reduce(
        (sum, entry) => sum + (entry.decodedBodySize || entry.transferSize),
        0,
      ),
      domContentLoadedMs:
        navigation.domContentLoadedEventEnd - navigation.startTime,
    };
  });
  expect(metrics.totalAssetBytes).toBeLessThanOrEqual(900 * 1024);
  expect(metrics.domContentLoadedMs).toBeLessThanOrEqual(5_000);
});
