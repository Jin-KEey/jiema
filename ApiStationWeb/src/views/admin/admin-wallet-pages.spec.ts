import { flushPromises, mount } from "@vue/test-utils";
import { createPinia, setActivePinia } from "pinia";
import { defineComponent } from "vue";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createMemoryHistory, createRouter } from "vue-router";

import { writeCsrfToken } from "@/api/csrf-vault";
import type { WalletAccountItem, WalletRechargeItem, WalletTransactionItem } from "@/api/wallet";
import { useAuthStore } from "@/stores/auth";
import { failureResponse, successResponse } from "@/tests/contract-fixtures";

import AdminWalletView from "./AdminWalletView.vue";

const fetchMock = vi.fn<typeof fetch>();
const EmptyView = defineComponent({ template: "<div></div>" });

beforeEach(() => { fetchMock.mockReset(); vi.stubGlobal("fetch", fetchMock); writeCsrfToken({ headerName: "X-FIXTURE-CSRF", token: "synthetic-csrf" }); });

describe("admin wallet pages", () => {
  it("reads the latest account and submits one versioned status request", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(page([account()])));
    const wrapper = await mountPage("accounts");
    await flushPromises();

    fetchMock.mockResolvedValueOnce(successResponse(account("4")));
    await wrapper.findAll("button").find((item) => item.text() === "状态管理")!.trigger("click");
    await flushPromises();
    await wrapper.get("#admin-target-status").setValue("FROZEN");
    await wrapper.get("#admin-action-reason").setValue("风险人工复核");
    fetchMock
      .mockResolvedValueOnce(successResponse({ ...account("5"), status: "FROZEN" }))
      .mockResolvedValueOnce(successResponse(page([{ ...account("5"), status: "FROZEN" }])));
    await wrapper.get(".api-client-form").trigger("submit");
    await flushPromises();

    const patchCall = fetchMock.mock.calls.find(([, init]) => init?.method === "PATCH");
    expect(patchCall?.[0]).toBe("/admin-api/wallet/accounts/100/status");
    expect(patchCall?.[1]?.body).toBe('{"status":"FROZEN","version":"4","reason":"风险人工复核"}');
    expect(wrapper.text()).toContain("状态已更新");
    expect(wrapper.text()).not.toMatch(/调账|修改余额/);
    wrapper.unmount();
  });

  it.each(["conflict", "transport-unknown"] as const)("reconciles %s by reading latest account and never replays the PATCH", async (failureKind) => {
    fetchMock.mockResolvedValueOnce(successResponse(page([account()])));
    const wrapper = await mountPage("accounts");
    await flushPromises();

    fetchMock.mockResolvedValueOnce(successResponse(account("4")));
    await wrapper.findAll("button").find((item) => item.text() === "状态管理")!.trigger("click");
    await flushPromises();
    await wrapper.get("#admin-target-status").setValue("FROZEN");
    await wrapper.get("#admin-action-reason").setValue("风险人工复核");
    if (failureKind === "conflict") fetchMock.mockResolvedValueOnce(failureResponse(409, "WALLET_ACCOUNT_STATE_CONFLICT"));
    else fetchMock.mockRejectedValueOnce(new Error("synthetic transport unknown"));
    fetchMock
      .mockResolvedValueOnce(successResponse({ ...account("5"), status: "FROZEN" }))
      .mockResolvedValueOnce(successResponse(page([{ ...account("5"), status: "FROZEN" }])));
    await wrapper.get(".api-client-form").trigger("submit");
    await flushPromises();

    expect(fetchMock.mock.calls.filter(([, init]) => init?.method === "PATCH")).toHaveLength(1);
    expect(fetchMock.mock.calls.filter(([url]) => url === "/admin-api/wallet/accounts/100")).toHaveLength(2);
    expect(wrapper.text()).toContain("不会自动重放状态请求");
    expect(wrapper.text()).toContain("v5");
    wrapper.unmount();
  });

  it.each(["recharges", "transactions"] as const)("keeps %s read-only and omits idempotency keys", async (kind) => {
    const record = kind === "recharges" ? recharge() : transaction();
    fetchMock.mockResolvedValueOnce(successResponse(page([record])));
    const wrapper = await mountPage(kind);
    await flushPromises();
    fetchMock.mockResolvedValueOnce(successResponse(record));
    await wrapper.findAll("button").find((item) => item.text() === "详情")!.trigger("click");
    await flushPromises();

    expect(wrapper.text()).not.toContain("synthetic-sensitive-idempotency-key");
    expect(wrapper.findAll("button").map((item) => item.text())).not.toEqual(expect.arrayContaining(["调账", "冲正", "退款", "补单"]));
    expect(fetchMock.mock.calls.some(([, init]) => init?.method && init.method !== "GET")).toBe(false);
    wrapper.unmount();
  });
});

async function mountPage(kind: "accounts" | "recharges" | "transactions") {
  const pinia = createPinia(); setActivePinia(pinia);
  const auth = useAuthStore(pinia); auth.user = { id: "1", username: "AdminFixture", nickname: null, roles: ["ADMIN"] }; auth.initialized = true;
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: "/:pathMatch(.*)*", component: EmptyView }] });
  await router.push(`/admin/wallet/${kind}`); await router.isReady();
  return mount(AdminWalletView, { props: { kind }, global: { plugins: [pinia, router] } });
}
function page<T>(items: T[]) { return { items, page: "0", size: "20", totalElements: String(items.length), totalPages: items.length ? "1" : "0" }; }
function account(version = "3"): WalletAccountItem { return { id: "100", userId: "9001", currency: "CNY", availableBalance: "10.0000", frozenBalance: "1.0000", status: "ACTIVE", version, createdAt: "2026-08-05T09:00:00", updatedAt: "2026-08-05T09:01:00" }; }
function recharge(): WalletRechargeItem { return { id: "101", rechargeNo: "WR_SYNTHETIC_001", userId: "9001", accountId: "100", amount: "5.0000", currency: "CNY", channel: "TEST", externalTradeNo: null, idempotencyKey: "synthetic-sensitive-idempotency-key", status: "PAID", paidAt: "2026-08-05T09:05:00", expiresAt: null, remark: null, version: "1", createdAt: "2026-08-05T09:04:00", updatedAt: "2026-08-05T09:05:00" }; }
function transaction(): WalletTransactionItem { return { id: "102", transactionNo: "WT_SYNTHETIC_001", accountId: "100", userId: "9001", type: "DEBIT", bizNo: "SO_SYNTHETIC_001", direction: "OUT", amount: "1.2300", currency: "CNY", availableBefore: "10.0000", availableAfter: "8.7700", frozenBefore: "1.2300", frozenAfter: "0.0000", idempotencyKey: "synthetic-sensitive-idempotency-key", referenceTransactionNo: null, remark: null, createdAt: "2026-08-05T09:10:00" }; }
