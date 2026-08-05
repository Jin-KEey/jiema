import { flushPromises, mount } from "@vue/test-utils";
import { createPinia, setActivePinia } from "pinia";
import { defineComponent } from "vue";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createMemoryHistory, createRouter } from "vue-router";

import type { AdminOrderHistoryPage } from "@/api/admin";
import type { OrderView } from "@/api/order";
import { useAuthStore } from "@/stores/auth";
import { successResponse } from "@/tests/contract-fixtures";

import AdminOrderDetailView from "./AdminOrderDetailView.vue";
import AdminOrderListView from "./AdminOrderListView.vue";

const fetchMock = vi.fn<typeof fetch>();
const EmptyView = defineComponent({ template: "<div></div>" });

beforeEach(() => { fetchMock.mockReset(); vi.stubGlobal("fetch", fetchMock); });

describe("admin order pages", () => {
  it("validates filters, queries from page zero and never exposes a write action", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(page([order()])));
    const wrapper = await mountPage(AdminOrderListView, "/admin/orders");
    await flushPromises();

    await wrapper.get("#admin-order-user").setValue("0");
    await wrapper.get(".filter-grid").trigger("submit");
    expect(wrapper.text()).toContain("必须为正整数字符串");
    expect(fetchMock).toHaveBeenCalledTimes(1);

    await wrapper.get("#admin-order-user").setValue("9001");
    await wrapper.get("#admin-order-status").setValue("WAITING_MESSAGE");
    await wrapper.get("#admin-order-no").setValue(" SO_SYNTHETIC_001 ");
    fetchMock.mockResolvedValueOnce(successResponse(page([])));
    await wrapper.get(".filter-grid").trigger("submit");
    await flushPromises();

    expect(fetchMock.mock.calls[1]?.[0]).toBe("/admin-api/orders?userId=9001&status=WAITING_MESSAGE&orderNo=SO_SYNTHETIC_001&page=0&size=20");
    expect(fetchMock.mock.calls.some(([, init]) => init?.method && init.method !== "GET")).toBe(false);
    expect(wrapper.findAll("button").map((item) => item.text())).not.toEqual(expect.arrayContaining(["强制完成", "退款", "取消订单"]));
    wrapper.unmount();
  });

  it("loads order detail and independent history using read-only requests", async () => {
    const history: AdminOrderHistoryPage = { orderNo: order().orderNo, items: [{ fromStatus: "CREATED", toStatus: "ALLOCATING", reasonCode: "ORDER_ALLOCATION_STARTED", reasonMessage: null, operatorType: "SYSTEM", operatorId: null, traceId: "synthetic-trace", createdAt: "2026-08-05T09:02:00" }], page: "0", size: "20", totalElements: "1", totalPages: "1" };
    fetchMock.mockResolvedValueOnce(successResponse(order())).mockResolvedValueOnce(successResponse(history));
    const wrapper = await mountPage(AdminOrderDetailView, `/admin/orders/${order().orderNo}`);
    await flushPromises();

    expect(fetchMock.mock.calls.map(([url]) => url)).toEqual(["/admin-api/orders/SO_SYNTHETIC_001", "/admin-api/orders/SO_SYNTHETIC_001/history?page=0&size=20"]);
    expect(wrapper.text()).toContain("ORDER_ALLOCATION_STARTED");
    expect(wrapper.text()).toContain("1.23 CNY");
    expect(fetchMock.mock.calls.some(([, init]) => init?.method && init.method !== "GET")).toBe(false);
    wrapper.unmount();
  });
});

async function mountPage(component: typeof AdminOrderListView | typeof AdminOrderDetailView, path: string) {
  const pinia = createPinia(); setActivePinia(pinia);
  const auth = useAuthStore(pinia); auth.user = { id: "1", username: "AdminFixture", nickname: null, roles: ["ADMIN"] }; auth.initialized = true;
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: "/admin/orders", component: EmptyView }, { path: "/admin/orders/:orderNo", component: EmptyView }, { path: "/:pathMatch(.*)*", component: EmptyView }] });
  await router.push(path); await router.isReady();
  return mount(component, { global: { plugins: [pinia, router] } });
}
function page<T>(items: T[]) { return { items, page: "0", size: "20", totalElements: String(items.length), totalPages: items.length ? "1" : "0" }; }
function order(): OrderView { return { orderNo: "SO_SYNTHETIC_001", userId: "9001", productSkuId: "20", skuName: "Telegram 中国", countryCode: "CN", serviceCode: "TELEGRAM", salePrice: "1.2300", currency: "CNY", status: "WAITING_MESSAGE", allocatedAt: "2026-08-05T09:01:00", messageReceivedAt: null, completedAt: null, cancelledAt: null, expiresAt: "2026-08-05T09:20:00", version: "2", createdAt: "2026-08-05T09:00:00", updatedAt: "2026-08-05T09:02:00" }; }
