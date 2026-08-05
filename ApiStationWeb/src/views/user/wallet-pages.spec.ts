import { flushPromises, mount } from "@vue/test-utils";
import { createPinia, setActivePinia } from "pinia";
import { defineComponent } from "vue";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createMemoryHistory, createRouter } from "vue-router";

import { writeCsrfToken } from "@/api/csrf-vault";
import type {
  WalletAccountItem,
  WalletRechargeItem,
  WalletTransactionItem,
} from "@/api/wallet";
import { useAuthStore } from "@/stores/auth";
import { successResponse } from "@/tests/contract-fixtures";

import WalletAccountsView from "./WalletAccountsView.vue";
import WalletRechargesView from "./WalletRechargesView.vue";
import WalletTransactionsView from "./WalletTransactionsView.vue";

const fetchMock = vi.fn<typeof fetch>();
const EmptyView = defineComponent({ template: "<div></div>" });

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
  writeCsrfToken({ headerName: "X-FIXTURE-CSRF", token: "synthetic-csrf" });
});

describe("wallet accounts", () => {
  it.each([201, 200])("accepts the backend account result for HTTP %i", async (status) => {
    fetchMock.mockResolvedValueOnce(successResponse([]));
    const wrapper = await mountPage(WalletAccountsView, "/wallet");
    await flushPromises();
    expect(wrapper.text()).toContain("还没有钱包账户");

    await wrapper.get(".page-heading .button--primary").trigger("click");
    await wrapper.get("#wallet-currency").setValue(" cny ");
    fetchMock
      .mockResolvedValueOnce(successResponse(account(), status))
      .mockResolvedValueOnce(successResponse([account()]));
    await wrapper.get(".wallet-open-form").trigger("submit");
    await flushPromises();

    const post = fetchMock.mock.calls.find(([, init]) => init?.method === "POST");
    expect(post?.[1]?.body).toBe('{"currency":"CNY"}');
    expect(wrapper.text()).toContain("CNY 账户已可用");
    expect(wrapper.text()).toContain("10.00 CNY");
    wrapper.unmount();
  });

  it("rechecks an unknown account result and never submits twice", async () => {
    fetchMock.mockResolvedValueOnce(successResponse([]));
    const wrapper = await mountPage(WalletAccountsView, "/wallet");
    await flushPromises();

    await wrapper.get(".page-heading .button--primary").trigger("click");
    await wrapper.get("#wallet-currency").setValue("CNY");
    fetchMock
      .mockRejectedValueOnce(new Error("synthetic transport unknown"))
      .mockResolvedValueOnce(successResponse([account()]));
    await wrapper.get(".wallet-open-form").trigger("submit");
    await flushPromises();

    expect(fetchMock.mock.calls.filter(([, init]) => init?.method === "POST")).toHaveLength(1);
    expect(wrapper.text()).toContain("账户已经存在，无需再次提交");
    wrapper.unmount();
  });

  it("shows multiple account facts and prevents TEST recharge from a frozen account", async () => {
    fetchMock.mockResolvedValueOnce(successResponse([account(), account("USD", "FROZEN")]));
    const wrapper = await mountPage(WalletAccountsView, "/wallet");
    await flushPromises();

    expect(wrapper.findAll(".wallet-account-card")).toHaveLength(2);
    expect(wrapper.text()).toContain("已冻结");
    expect(wrapper.text()).toContain("冻结账户不可充值");
    expect(
      wrapper
        .findAll(".wallet-account-card a")
        .filter((link) => link.text().includes("TEST 充值")),
    ).toHaveLength(1);
    wrapper.unmount();
  });
});

describe("TEST recharge", () => {
  it("rejects non-decimal input and explicitly retries an unknown result with the same key", async () => {
    vi.spyOn(crypto, "randomUUID").mockReturnValue(
      "00000000-0000-4000-8000-000000000031",
    );
    fetchMock
      .mockResolvedValueOnce(successResponse([account()]))
      .mockResolvedValueOnce(successResponse(rechargePage([])));
    const wrapper = await mountPage(
      WalletRechargesView,
      "/wallet/recharges?currency=CNY",
    );
    await flushPromises();

    await wrapper.get(".page-heading .button--primary").trigger("click");
    await wrapper.get("#recharge-amount").setValue("1e3");
    await wrapper.get(".recharge-form").trigger("submit");
    expect(wrapper.text()).toContain("普通十进制字符串");
    expect(fetchMock).toHaveBeenCalledTimes(2);

    await wrapper.get("#recharge-amount").setValue("1.2300");
    fetchMock.mockRejectedValueOnce(new Error("synthetic recharge unknown"));
    await wrapper.get(".recharge-form").trigger("submit");
    await flushPromises();
    expect(wrapper.text()).toContain("上次充值结果尚未确认");

    fetchMock
      .mockResolvedValueOnce(successResponse(recharge(), 200))
      .mockResolvedValueOnce(successResponse(rechargePage([recharge()])))
      .mockResolvedValueOnce(successResponse([account("CNY", "ACTIVE", "11.2300")]));
    await wrapper.get(".recharge-form").trigger("submit");
    await flushPromises();

    const posts = fetchMock.mock.calls.filter(([, init]) => init?.method === "POST");
    expect(posts).toHaveLength(2);
    expect(posts[0]?.[1]?.body).toBe(posts[1]?.[1]?.body);
    expect(posts[0]?.[1]?.body).toContain('"amount":"1.2300"');
    expect(posts[0]?.[1]?.body).toContain(
      '"idempotencyKey":"web-recharge-00000000-0000-4000-8000-000000000031"',
    );
    expect(wrapper.text()).toContain("TEST 充值 WR_SYNTHETIC_001 已记录");
    wrapper.unmount();
  });

  it("loads a whitelisted recharge detail with nullable external fields", async () => {
    fetchMock
      .mockResolvedValueOnce(successResponse([account()]))
      .mockResolvedValueOnce(successResponse(rechargePage([recharge()])));
    const wrapper = await mountPage(WalletRechargesView, "/wallet/recharges");
    await flushPromises();

    fetchMock.mockResolvedValueOnce(successResponse(recharge()));
    await wrapper.get(".text-button").trigger("click");
    await flushPromises();

    expect(fetchMock.mock.calls[2]?.[0]).toBe(
      "/api/wallet/recharges/WR_SYNTHETIC_001",
    );
    expect(wrapper.get(".wallet-record-detail").text()).toContain("外部交易号");
    expect(wrapper.get(".wallet-record-detail").text()).toContain("—");
    expect(wrapper.get(".wallet-record-detail").text()).not.toContain(
      "synthetic-recharge-key",
    );

    await wrapper.get("#recharge-filter-currency").setValue("CNY");
    await wrapper.get("#recharge-filter-status").setValue("PAID");
    fetchMock.mockResolvedValueOnce(successResponse(rechargePage([])));
    await wrapper.get(".filter-grid").trigger("submit");
    await flushPromises();
    expect(fetchMock.mock.calls[3]?.[0]).toBe(
      "/api/wallet/recharges?currency=CNY&channel=TEST&status=PAID&page=0&size=20",
    );
    wrapper.unmount();
  });
});

describe("wallet transactions", () => {
  it("filters from page zero, loads details and never issues a write request", async () => {
    fetchMock
      .mockResolvedValueOnce(successResponse([account()]))
      .mockResolvedValueOnce(successResponse(transactionPage([transaction()])));
    const wrapper = await mountPage(
      WalletTransactionsView,
      "/wallet/transactions?currency=CNY",
    );
    await flushPromises();

    fetchMock.mockResolvedValueOnce(successResponse(transaction()));
    await wrapper.get(".text-button").trigger("click");
    await flushPromises();
    expect(wrapper.get(".wallet-record-detail").text()).toContain("10.00 CNY → 8.77 CNY");

    await wrapper.get("#transaction-filter-type").setValue("FREEZE");
    await wrapper.get("#transaction-filter-direction").setValue("FREEZE");
    await wrapper.get("#transaction-filter-biz-no").setValue(" SO_SYNTHETIC_001 ");
    fetchMock.mockResolvedValueOnce(successResponse(transactionPage([])));
    await wrapper.get(".filter-grid--wallet-transactions").trigger("submit");
    await flushPromises();

    expect(fetchMock.mock.calls[3]?.[0]).toBe(
      "/api/wallet/transactions?currency=CNY&type=FREEZE&direction=FREEZE&bizNo=SO_SYNTHETIC_001&page=0&size=20",
    );
    expect(fetchMock.mock.calls.some(([, init]) => init?.method && init.method !== "GET")).toBe(false);
    wrapper.unmount();
  });
});

async function mountPage(
  component:
    | typeof WalletAccountsView
    | typeof WalletRechargesView
    | typeof WalletTransactionsView,
  path: string,
) {
  const pinia = createPinia();
  setActivePinia(pinia);
  const auth = useAuthStore(pinia);
  auth.user = {
    id: "900000000000000001",
    username: "SyntheticWalletUser",
    nickname: "合成钱包用户",
    roles: ["USER"],
  };
  auth.initialized = true;
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: "/dashboard", component: EmptyView },
      { path: "/wallet", component: EmptyView },
      { path: "/wallet/recharges", component: EmptyView },
      { path: "/wallet/transactions", component: EmptyView },
      { path: "/products", component: EmptyView },
      { path: "/orders", component: EmptyView },
      { path: "/settings/security", component: EmptyView },
    ],
  });
  await router.push(path);
  await router.isReady();
  return mount(component, { global: { plugins: [pinia, router] } });
}

function account(
  currency = "CNY",
  status: WalletAccountItem["status"] = "ACTIVE",
  availableBalance = "10.0000",
): WalletAccountItem {
  return {
    id: currency === "CNY" ? "900000000000000010" : "900000000000000011",
    userId: "900000000000000001",
    currency,
    availableBalance,
    frozenBalance: status === "FROZEN" ? "2.0000" : "0.0000",
    status,
    version: "0",
    createdAt: "2026-08-05T09:00:00",
    updatedAt: "2026-08-05T09:01:00",
  };
}

function recharge(): WalletRechargeItem {
  return {
    id: "900000000000000020",
    rechargeNo: "WR_SYNTHETIC_001",
    userId: "900000000000000001",
    accountId: "900000000000000010",
    amount: "1.2300",
    currency: "CNY",
    channel: "TEST",
    externalTradeNo: null,
    idempotencyKey: "synthetic-recharge-key",
    status: "PAID",
    paidAt: "2026-08-05T09:05:00",
    expiresAt: null,
    remark: null,
    version: "1",
    createdAt: "2026-08-05T09:05:00",
    updatedAt: "2026-08-05T09:05:00",
  };
}

function rechargePage(items: WalletRechargeItem[]) {
  return {
    items,
    page: "0",
    size: "20",
    totalElements: String(items.length),
    totalPages: items.length ? "1" : "0",
  };
}

function transaction(): WalletTransactionItem {
  return {
    id: "900000000000000030",
    transactionNo: "WT_SYNTHETIC_001",
    accountId: "900000000000000010",
    userId: "900000000000000001",
    type: "DEBIT",
    bizNo: "SO_SYNTHETIC_001",
    direction: "OUT",
    amount: "1.2300",
    currency: "CNY",
    availableBefore: "10.0000",
    availableAfter: "8.7700",
    frozenBefore: "1.2300",
    frozenAfter: "0.0000",
    idempotencyKey: "synthetic-transaction-key",
    referenceTransactionNo: null,
    remark: null,
    createdAt: "2026-08-05T09:10:00",
  };
}

function transactionPage(items: WalletTransactionItem[]) {
  return {
    items,
    page: "0",
    size: "20",
    totalElements: String(items.length),
    totalPages: items.length ? "1" : "0",
  };
}
