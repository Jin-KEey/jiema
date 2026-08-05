import { flushPromises, mount, type VueWrapper } from "@vue/test-utils";
import { createPinia, setActivePinia } from "pinia";
import { defineComponent } from "vue";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createMemoryHistory, createRouter } from "vue-router";

import type { ApiClientItem } from "@/api/api-client";
import { writeCsrfToken } from "@/api/csrf-vault";
import { useAuthStore } from "@/stores/auth";
import { failureResponse, successResponse } from "@/tests/contract-fixtures";

import ApiClientDetailView from "./ApiClientDetailView.vue";
import ApiClientListView from "./ApiClientListView.vue";

const fetchMock = vi.fn<typeof fetch>();
const EmptyView = defineComponent({ template: "<div></div>" });

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
  writeCsrfToken({ headerName: "X-FIXTURE-CSRF", token: "synthetic-csrf" });
});

describe("API Client list and creation", () => {
  it("filters and pages the owned Client list", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(page([client()], "0", "2")));
    const wrapper = await mountPage(ApiClientListView, "/api-clients");
    await flushPromises();
    expect(wrapper.text()).toContain("client_fixture_001");

    fetchMock.mockResolvedValueOnce(successResponse(page([], "0", "2")));
    await wrapper.get("#api-client-keyword").setValue(" 合成客户端 ");
    await wrapper.get("#api-client-status").setValue("ACTIVE");
    await wrapper.get(".filter-grid").trigger("submit");
    await flushPromises();
    expect(fetchMock.mock.calls[1]?.[0]).toBe("/api/api-clients?keyword=%E5%90%88%E6%88%90%E5%AE%A2%E6%88%B7%E7%AB%AF&status=ACTIVE&page=0&size=20");

    fetchMock.mockResolvedValueOnce(successResponse(page([], "1", "2")));
    await wrapper.findAll(".paged-table__pagination button")[1]?.trigger("click");
    await flushPromises();
    expect(fetchMock.mock.calls[2]?.[0]).toContain("page=1&size=20");
    wrapper.unmount();
  });

  it("creates with current-password reauthentication and keeps the Secret masked until requested", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(page([])));
    const wrapper = await mountPage(ApiClientListView, "/api-clients");
    await flushPromises();
    await button(wrapper, "创建 API Client").trigger("click");
    await wrapper.get("#api-client-name").setValue(" 合成创建客户端 ");
    await wrapper.get("#api-client-rate").setValue("120");
    await wrapper.get("#api-client-current-password").setValue("Fixture9!");
    fetchMock
      .mockResolvedValueOnce(successResponse({ client: client("ACTIVE", "0", "合成创建客户端"), clientSecret: "synthetic-one-time-secret" }, 201))
      .mockResolvedValueOnce(successResponse(page([client("ACTIVE", "0", "合成创建客户端")])));
    await wrapper.get(".api-client-form").trigger("submit");
    await flushPromises();

    const post = fetchMock.mock.calls.find(([, init]) => init?.method === "POST");
    expect(post?.[1]?.body).toContain('"currentPassword":"Fixture9!"');
    expect(post?.[1]?.body).toContain('"rateLimitPerMinute":120');
    expect((wrapper.get(".secret-value textarea").element as HTMLTextAreaElement).value).not.toContain("synthetic-one-time-secret");
    await button(wrapper, "显示 Secret").trigger("click");
    expect((wrapper.get(".secret-value textarea").element as HTMLTextAreaElement).value).toBe("synthetic-one-time-secret");
    await button(wrapper, "我已安全保存并关闭").trigger("click");
    expect(wrapper.find(".secret-value").exists()).toBe(false);
    wrapper.unmount();
  });

  it("re-queries an unknown creation exactly once and never offers blind replay", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(page([])));
    const wrapper = await mountPage(ApiClientListView, "/api-clients");
    await flushPromises();
    await button(wrapper, "创建 API Client").trigger("click");
    await wrapper.get("#api-client-name").setValue("合成未知客户端");
    await wrapper.get("#api-client-current-password").setValue("Fixture9!");
    fetchMock
      .mockRejectedValueOnce(new Error("synthetic transport unknown"))
      .mockResolvedValueOnce(successResponse(page([client("ACTIVE", "0", "合成未知客户端")])));
    await wrapper.get(".api-client-form").trigger("submit");
    await flushPromises();

    expect(fetchMock.mock.calls.filter(([, init]) => init?.method === "POST")).toHaveLength(1);
    expect(wrapper.text()).toContain("创建结果尚未确认");
    expect(wrapper.text()).toContain("不要直接重复创建");
    expect(wrapper.find("#api-client-current-password").exists()).toBe(false);
    wrapper.unmount();
  });
});

describe("API Client high-risk detail operations", () => {
  it("submits latest version, reason and password for whitelist, reset and disable", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(client()));
    const wrapper = await mountPage(ApiClientDetailView, "/api-clients/client_fixture_001");
    await flushPromises();

    await button(wrapper, "编辑").trigger("click");
    await wrapper.get("#api-client-whitelist").setValue(" 203.0.113.0/24 \n2001:DB8::1");
    await fillAction(wrapper, "合成白名单", "Fixture9!");
    fetchMock.mockResolvedValueOnce(successResponse(client("ACTIVE", "1", "合成客户端", ["203.0.113.0/24", "2001:db8:0:0:0:0:0:1"])));
    await wrapper.get(".api-client-form").trigger("submit");
    await flushPromises();
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === "PUT");
    expect(put?.[1]?.body).toContain('"version":"0"');
    expect(put?.[1]?.body).toContain('"reason":"合成白名单"');
    expect(put?.[1]?.body).toContain('"currentPassword":"Fixture9!"');
    expect(wrapper.text()).toContain("2001:db8:0:0:0:0:0:1");

    await button(wrapper, "轮换 Secret").trigger("click");
    await fillAction(wrapper, "合成轮换", "Fixture9!");
    fetchMock.mockResolvedValueOnce(successResponse({ client: client("ACTIVE", "2"), clientSecret: "synthetic-rotated-secret" }));
    await wrapper.get(".api-client-form").trigger("submit");
    await flushPromises();
    const reset = fetchMock.mock.calls.find(([url]) => String(url).endsWith("/secret/reset"));
    expect(reset?.[1]?.body).toContain('"version":"1"');
    expect((wrapper.get(".secret-value textarea").element as HTMLTextAreaElement).value).not.toContain("synthetic-rotated-secret");
    await button(wrapper, "我已安全保存并关闭").trigger("click");

    await button(wrapper, "禁用 Client").trigger("click");
    await fillAction(wrapper, "合成禁用", "Fixture9!");
    fetchMock.mockResolvedValueOnce(successResponse(client("DISABLED", "3")));
    await wrapper.get(".api-client-form").trigger("submit");
    await flushPromises();
    const disable = fetchMock.mock.calls.find(([url]) => String(url).endsWith("/disable"));
    expect(disable?.[1]?.body).toContain('"version":"2"');
    expect(wrapper.text()).toContain("API Client 已禁用");
    expect(wrapper.find("#api-client-action-password").exists()).toBe(false);
    wrapper.unmount();
  });

  it.each([
    ["409 conflict", () => Promise.resolve(failureResponse(409, "OPENAPI_API_CLIENT_STATE_CONFLICT")), "检测到并发修改"],
    ["transport unknown", () => Promise.reject(new Error("synthetic transport unknown")), "操作结果尚未确认"],
  ])("refreshes after %s and never automatically replays", async (_label, failedResult, notice) => {
    fetchMock.mockResolvedValueOnce(successResponse(client()));
    const wrapper = await mountPage(ApiClientDetailView, "/api-clients/client_fixture_001");
    await flushPromises();
    await button(wrapper, "禁用 Client").trigger("click");
    await fillAction(wrapper, "合成并发禁用", "Fixture9!");
    fetchMock.mockImplementationOnce(failedResult).mockResolvedValueOnce(successResponse(client("ACTIVE", "1")));
    await wrapper.get(".api-client-form").trigger("submit");
    await flushPromises();

    expect(fetchMock.mock.calls.filter(([url]) => String(url).endsWith("/disable"))).toHaveLength(1);
    expect(wrapper.text()).toContain(notice);
    expect(wrapper.text()).toContain("显式");
    expect(wrapper.find("[role='dialog']").exists()).toBe(false);
    wrapper.unmount();
  });

  it("renders an ownership-safe 404 without a mutation entry point", async () => {
    fetchMock.mockResolvedValueOnce(failureResponse(404, "OPENAPI_API_CLIENT_NOT_FOUND"));
    const wrapper = await mountPage(ApiClientDetailView, "/api-clients/client_fixture_404");
    await flushPromises();
    expect(wrapper.text()).toContain("不存在或不属于当前用户");
    expect(wrapper.text()).not.toContain("轮换 Secret");
    expect(fetchMock.mock.calls.some(([, init]) => init?.method && init.method !== "GET")).toBe(false);
    wrapper.unmount();
  });
});

async function mountPage(component: typeof ApiClientListView | typeof ApiClientDetailView, path: string): Promise<VueWrapper> {
  const pinia = createPinia();
  setActivePinia(pinia);
  const auth = useAuthStore(pinia);
  auth.user = { id: "900000000000000001", username: "SyntheticClientUser", nickname: "合成客户端用户", roles: ["USER"] };
  auth.initialized = true;
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: "/dashboard", component: EmptyView },
      { path: "/api-clients", component: EmptyView },
      { path: "/api-clients/:clientId", component: EmptyView },
      { path: "/products", component: EmptyView },
      { path: "/orders", component: EmptyView },
      { path: "/wallet", component: EmptyView },
      { path: "/settings/security", component: EmptyView },
    ],
  });
  await router.push(path);
  await router.isReady();
  return mount(component, { global: { plugins: [pinia, router] } });
}

function button(wrapper: VueWrapper, label: string) {
  const found = wrapper.findAll("button").find((item) => item.text() === label);
  if (!found) throw new Error(`missing button: ${label}`);
  return found;
}

async function fillAction(wrapper: VueWrapper, reason: string, password: string): Promise<void> {
  await wrapper.get("#api-client-action-reason").setValue(reason);
  await wrapper.get("#api-client-action-password").setValue(password);
}

function client(
  status: ApiClientItem["status"] = "ACTIVE",
  version = "0",
  clientName = "合成客户端",
  ipWhitelist: string[] = [],
): ApiClientItem {
  return {
    id: "9223372036854775806",
    clientId: "client_fixture_001",
    clientName,
    rateLimitPerMinute: "60",
    status,
    lastUsedAt: null,
    expiresAt: null,
    secretRotatedAt: "2026-08-05T12:00:00",
    ipWhitelist,
    version,
    createdAt: "2026-08-05T12:00:00",
    updatedAt: "2026-08-05T12:00:00",
  };
}

function page(items: ApiClientItem[], current = "0", totalPages = items.length ? "1" : "0") {
  return { items, page: current, size: "20", totalElements: String(items.length), totalPages };
}
