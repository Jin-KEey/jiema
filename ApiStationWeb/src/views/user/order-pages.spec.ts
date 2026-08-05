import { flushPromises, mount } from "@vue/test-utils";
import { createPinia, setActivePinia } from "pinia";
import { defineComponent } from "vue";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  createMemoryHistory,
  createRouter,
  type Router,
} from "vue-router";

import type { ProductItem } from "@/api/catalog";
import type {
  OrderItem,
  OrderStatusHistoryPage,
  OrderView,
} from "@/api/order";
import { writeCsrfToken } from "@/api/csrf-vault";
import { useAuthStore } from "@/stores/auth";
import {
  failureResponse,
  successResponse,
} from "@/tests/contract-fixtures";

import OrderDetailView from "./OrderDetailView.vue";
import OrderListView from "./OrderListView.vue";
import ProductCatalogView from "./ProductCatalogView.vue";

const fetchMock = vi.fn<typeof fetch>();
const EmptyView = defineComponent({ template: "<div></div>" });

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
  writeCsrfToken({ headerName: "X-FIXTURE-CSRF", token: "synthetic-csrf" });
});

afterEach(() => {
  vi.useRealTimers();
});

describe("product catalog", () => {
  it("resets filters to page zero and explicitly retries one order action with the same key", async () => {
    vi.spyOn(crypto, "randomUUID").mockReturnValue(
      "00000000-0000-4000-8000-000000000011",
    );
    fetchMock
      .mockResolvedValueOnce(successResponse([country()]))
      .mockResolvedValueOnce(successResponse([service()]))
      .mockResolvedValueOnce(successResponse(productPage()))
      .mockResolvedValueOnce(successResponse(productPage()));
    const { wrapper, router } = await mountPage(
      ProductCatalogView,
      "/products",
    );
    await flushPromises();

    await wrapper.get("#catalog-country").setValue(country().id);
    await wrapper.get("#catalog-service").setValue(service().id);
    await wrapper.get("form").trigger("submit");
    await flushPromises();
    expect(fetchMock.mock.calls[3]?.[0]).toBe(
      "/api/products?countryId=900000000000000003&serviceId=900000000000000004&page=0&size=20",
    );

    await wrapper.get(".button--compact").trigger("click");
    fetchMock.mockRejectedValueOnce(new Error("synthetic network failure"));
    await wrapper
      .get(".dialog-card__actions .button--primary")
      .trigger("click");
    await flushPromises();
    expect(wrapper.text()).toContain("上次请求结果尚未确认");

    fetchMock.mockResolvedValueOnce(successResponse(createdOrder(), 200));
    await wrapper
      .get(".dialog-card__actions .button--primary")
      .trigger("click");
    await flushPromises();

    const createCalls = fetchMock.mock.calls.filter(
      ([, init]) => init?.method === "POST",
    );
    expect(createCalls).toHaveLength(2);
    expect(createCalls[0]?.[1]?.body).toBe(createCalls[1]?.[1]?.body);
    expect(createCalls[0]?.[1]?.body).toContain(
      '"idempotencyKey":"web-order-00000000-0000-4000-8000-000000000011"',
    );
    expect(router.currentRoute.value.fullPath).toBe(
      "/orders/SO_SYNTHETIC_001",
    );
    wrapper.unmount();
  });
});

describe("order list", () => {
  it("uses one paged request and never starts per-row polling", async () => {
    fetchMock.mockResolvedValueOnce(
      successResponse({
        items: [order("WAITING_MESSAGE", "1")],
        page: "0",
        size: "20",
        totalElements: "1",
        totalPages: "1",
      }),
    );
    const { wrapper } = await mountPage(OrderListView, "/orders");
    await flushPromises();

    expect(fetchMock).toHaveBeenCalledOnce();
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/orders?page=0&size=20");
    expect(wrapper.text()).toContain("SO_SYNTHETIC_001");

    fetchMock.mockResolvedValueOnce(
      successResponse({
        items: [],
        page: "0",
        size: "20",
        totalElements: "0",
        totalPages: "0",
      }),
    );
    await wrapper.get("#order-status").setValue("COMPLETED");
    await wrapper.get("#order-keyword").setValue("  合成商品  ");
    await wrapper.get("form").trigger("submit");
    await flushPromises();

    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(fetchMock.mock.calls[1]?.[0]).toBe(
      "/api/orders?status=COMPLETED&keyword=%E5%90%88%E6%88%90%E5%95%86%E5%93%81&page=0&size=20",
    );
    wrapper.unmount();
  });
});

describe("order detail cancellation", () => {
  it("refreshes after a 409 and requires another explicit confirmation", async () => {
    vi.useFakeTimers();
    fetchMock
      .mockResolvedValueOnce(successResponse(order("WAITING_MESSAGE", "1")))
      .mockResolvedValueOnce(successResponse(history("1")));
    const { wrapper } = await mountPage(
      OrderDetailView,
      "/orders/SO_SYNTHETIC_001",
    );
    await flushPromises();

    fetchMock
      .mockResolvedValueOnce(failureResponse(409, "COMMON_CONFLICT"))
      .mockResolvedValueOnce(successResponse(order("WAITING_MESSAGE", "2")))
      .mockResolvedValueOnce(successResponse(history("2")));
    await wrapper.get(".button--danger.button--wide").trigger("click");
    await wrapper.get("textarea").setValue("  合成取消原因  ");
    await wrapper
      .get(".dialog-card__actions .button--danger")
      .trigger("click");
    await flushPromises();

    const cancelCalls = fetchMock.mock.calls.filter(
      ([url, init]) =>
        String(url).endsWith("/cancel") && init?.method === "POST",
    );
    expect(cancelCalls).toHaveLength(1);
    expect(cancelCalls[0]?.[1]?.body).toContain('"version":"1"');
    expect(cancelCalls[0]?.[1]?.body).toContain('"reason":"合成取消原因"');
    expect(wrapper.text()).toContain("如需重试，请重新打开取消对话框");
    expect(wrapper.find("[role='dialog']").exists()).toBe(false);
    wrapper.unmount();
  });

  it("rechecks a transport-unknown cancellation and does not submit twice", async () => {
    vi.useFakeTimers();
    fetchMock
      .mockResolvedValueOnce(successResponse(order("WAITING_MESSAGE", "1")))
      .mockResolvedValueOnce(successResponse(history("1")));
    const { wrapper } = await mountPage(
      OrderDetailView,
      "/orders/SO_SYNTHETIC_001",
    );
    await flushPromises();

    fetchMock
      .mockRejectedValueOnce(new Error("synthetic transport unknown"))
      .mockResolvedValueOnce(successResponse(order("CANCELLED", "2")))
      .mockResolvedValueOnce(successResponse(history("2")));
    await wrapper.get(".button--danger.button--wide").trigger("click");
    await wrapper.get("textarea").setValue("合成取消原因");
    await wrapper
      .get(".dialog-card__actions .button--danger")
      .trigger("click");
    await flushPromises();

    const cancelCalls = fetchMock.mock.calls.filter(
      ([url, init]) =>
        String(url).endsWith("/cancel") && init?.method === "POST",
    );
    expect(cancelCalls).toHaveLength(1);
    expect(wrapper.text()).toContain("订单已经取消，无需再次提交");
    expect(wrapper.text()).toContain("网站读取接口尚未提供");
    expect(
      fetchMock.mock.calls.some(([url]) => String(url).startsWith("/open-api/")),
    ).toBe(false);
    wrapper.unmount();
  });
});

async function mountPage(
  component: typeof ProductCatalogView | typeof OrderListView | typeof OrderDetailView,
  path: string,
): Promise<{ wrapper: ReturnType<typeof mount>; router: Router }> {
  const pinia = createPinia();
  setActivePinia(pinia);
  const auth = useAuthStore(pinia);
  auth.user = {
    id: "900000000000000001",
    username: "SyntheticUser",
    nickname: "合成用户",
    roles: ["USER"],
  };
  auth.initialized = true;
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: "/products", component: EmptyView },
      { path: "/orders", component: EmptyView },
      { path: "/orders/:orderNo", name: "order-detail", component: EmptyView },
      { path: "/settings/security", component: EmptyView },
    ],
  });
  await router.push(path);
  await router.isReady();
  const wrapper = mount(component, { global: { plugins: [pinia, router] } });
  return { wrapper, router };
}

function country() {
  return {
    id: "900000000000000003",
    countryCode: "CN",
    dialCode: "+86",
    nameCn: "合成国家",
    nameEn: "Synthetic Country",
    iconUrl: null,
  };
}

function service() {
  return {
    id: "900000000000000004",
    serviceCode: "FIXTURE",
    serviceName: "合成服务",
    platformName: "合成平台",
    description: null,
    iconUrl: null,
  };
}

function product(): ProductItem {
  return {
    id: "900000000000000002",
    skuCode: "SKU_SYNTHETIC_CN",
    countryId: country().id,
    countryCode: "CN",
    countryName: "合成国家",
    serviceId: service().id,
    serviceCode: "FIXTURE",
    serviceName: "合成服务",
    operatorCode: null,
    salePrice: "1.2300",
    currency: "CNY",
    validitySeconds: "600",
    dailyLimitPerUser: "3",
  };
}

function productPage() {
  return {
    items: [product()],
    page: "0",
    size: "20",
    totalElements: "1",
    totalPages: "1",
  };
}

function createdOrder(): OrderItem {
  return {
    id: "900000000000000005",
    ...order("CREATED", "0"),
  };
}

function order(status: OrderView["status"], version: string): OrderView {
  return {
    orderNo: "SO_SYNTHETIC_001",
    userId: "900000000000000001",
    productSkuId: "900000000000000002",
    countryCode: "CN",
    serviceCode: "FIXTURE",
    skuName: "合成测试商品",
    salePrice: "1.2300",
    currency: "CNY",
    status,
    allocatedAt: null,
    messageReceivedAt: null,
    completedAt: status === "COMPLETED" ? "2026-08-04T12:05:00" : null,
    cancelledAt: status === "CANCELLED" ? "2026-08-04T12:04:00" : null,
    expiresAt: "2026-08-04T12:10:00",
    version,
    createdAt: "2026-08-04T12:00:00",
    updatedAt: "2026-08-04T12:04:00",
  };
}

function history(version: string): OrderStatusHistoryPage {
  return {
    orderNo: "SO_SYNTHETIC_001",
    items: [
      {
        fromStatus: null,
        toStatus: "CREATED",
        reasonCode: "ORDER_CREATED",
        reasonMessage: "用户创建订单",
        operatorType: "USER",
        createdAt: "2026-08-04T12:00:00",
      },
    ],
    page: "0",
    size: "20",
    totalElements: version,
    totalPages: "1",
  };
}
