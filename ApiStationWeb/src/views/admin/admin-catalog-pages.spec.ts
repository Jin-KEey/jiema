import { flushPromises, mount } from "@vue/test-utils";
import { createPinia, setActivePinia } from "pinia";
import { defineComponent } from "vue";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createMemoryHistory, createRouter } from "vue-router";

import { writeCsrfToken } from "@/api/csrf-vault";
import type { AdminCatalogResource, AdminCountryItem, AdminServiceItem, AdminSkuItem } from "@/api/admin";
import { useAuthStore } from "@/stores/auth";
import { failureResponse, successResponse } from "@/tests/contract-fixtures";

import AdminCatalogView from "./AdminCatalogView.vue";

const fetchMock = vi.fn<typeof fetch>();
const EmptyView = defineComponent({ template: "<div></div>" });

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
  writeCsrfToken({ headerName: "X-FIXTURE-CSRF", token: "synthetic-csrf" });
});

describe("admin catalog pages", () => {
  it("creates a country once and reconciles an unknown result by reading the list", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(page([country()])));
    const wrapper = await mountPage("countries");
    await flushPromises();

    await wrapper.get(".page-heading .button--primary").trigger("click");
    await wrapper.get("#admin-catalog-code").setValue(" jp ");
    await wrapper.get("#admin-country-name-cn").setValue(" 日本 ");
    await wrapper.get("#admin-country-dial").setValue("+81");
    fetchMock
      .mockRejectedValueOnce(new Error("synthetic transport unknown"))
      .mockResolvedValueOnce(successResponse(page([country("2", "JP", "日本")])));
    await wrapper.get(".admin-catalog-form").trigger("submit");
    await flushPromises();

    const posts = fetchMock.mock.calls.filter(([, init]) => init?.method === "POST");
    expect(posts).toHaveLength(1);
    expect(posts[0]?.[1]?.body).toBe('{"sortNo":0,"countryCode":"JP","nameCn":"日本","dialCode":"+81","status":"ACTIVE"}');
    expect(wrapper.text()).toContain("创建结果尚未确认");
    expect(wrapper.find(".admin-catalog-form").exists()).toBe(false);
    wrapper.unmount();
  });

  it("reads the latest service version before editing and submits version plus reason", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(page([service()])));
    const wrapper = await mountPage("services");
    await flushPromises();

    fetchMock.mockResolvedValueOnce(successResponse(service("7")));
    await wrapper.findAll("button").find((item) => item.text() === "编辑")!.trigger("click");
    await flushPromises();
    await wrapper.get("#admin-service-name").setValue("更新后的服务");
    await wrapper.get("#admin-catalog-reason").setValue("修正展示名称");
    fetchMock
      .mockResolvedValueOnce(successResponse({ ...service("8"), serviceName: "更新后的服务" }))
      .mockResolvedValueOnce(successResponse(page([{ ...service("8"), serviceName: "更新后的服务" }])));
    await wrapper.get(".admin-catalog-form").trigger("submit");
    await flushPromises();

    expect(fetchMock.mock.calls[1]?.[0]).toBe("/admin-api/services/11");
    const put = fetchMock.mock.calls.find(([, init]) => init?.method === "PUT");
    expect(put?.[1]?.body).toContain('"version":"7"');
    expect(put?.[1]?.body).toContain('"reason":"修正展示名称"');
    expect(put?.[1]?.body).toContain('"serviceName":"更新后的服务"');
    wrapper.unmount();
  });

  it("loads SKU associations and preserves decimal and string identifiers on create", async () => {
    fetchMock
      .mockResolvedValueOnce(successResponse(page([country()])))
      .mockResolvedValueOnce(successResponse(page([service()])))
      .mockResolvedValueOnce(successResponse(page([sku()])));
    const wrapper = await mountPage("skus");
    await flushPromises();

    expect(fetchMock.mock.calls[0]?.[0]).toBe("/admin-api/countries?status=ACTIVE&page=0&size=100");
    expect(fetchMock.mock.calls[1]?.[0]).toBe("/admin-api/services?status=ACTIVE&page=0&size=100");
    await wrapper.get(".page-heading .button--primary").trigger("click");
    await wrapper.get("#admin-catalog-code").setValue("sku_jp_line");
    await wrapper.get("#admin-sku-country").setValue("10");
    await wrapper.get("#admin-sku-service").setValue("11");
    await wrapper.get("#admin-sku-operator").setValue("docomo");
    await wrapper.get("#admin-sku-price").setValue("12.3400");
    await wrapper.get("#admin-sku-validity").setValue("900");
    fetchMock
      .mockResolvedValueOnce(successResponse(sku("21", "SKU_JP_LINE"), 201))
      .mockResolvedValueOnce(successResponse(page([sku("21", "SKU_JP_LINE")])));
    await wrapper.get(".admin-catalog-form").trigger("submit");
    await flushPromises();

    const post = fetchMock.mock.calls.find(([, init]) => init?.method === "POST");
    expect(post?.[1]?.body).toContain('"countryId":"10"');
    expect(post?.[1]?.body).toContain('"serviceId":"11"');
    expect(post?.[1]?.body).toContain('"salePrice":"12.3400"');
    expect(post?.[1]?.body).toContain('"operatorCode":"DOCOMO"');
    wrapper.unmount();
  });

  it("does not replay a conflicting status change and keeps stable in-use delete errors actionable", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(page([country()])));
    const wrapper = await mountPage("countries");
    await flushPromises();

    fetchMock.mockResolvedValueOnce(successResponse(country("4")));
    await wrapper.findAll("button").find((item) => item.text() === "状态")!.trigger("click");
    await flushPromises();
    await wrapper.get("#admin-target-status").setValue("INACTIVE");
    await wrapper.get("#admin-action-reason").setValue("暂时停止销售");
    fetchMock
      .mockResolvedValueOnce(failureResponse(409, "PRODUCT_COUNTRY_STATE_CONFLICT"))
      .mockResolvedValueOnce(successResponse(page([{ ...country("5"), status: "INACTIVE" }])));
    await wrapper.get(".api-client-form").trigger("submit");
    await flushPromises();

    expect(fetchMock.mock.calls.filter(([, init]) => init?.method === "PATCH")).toHaveLength(1);
    expect(wrapper.text()).toContain("状态结果尚未确认");

    fetchMock.mockResolvedValueOnce(successResponse(country("5")));
    await wrapper.findAll("button").find((item) => item.text() === "删除")!.trigger("click");
    await flushPromises();
    await wrapper.get("#admin-action-reason").setValue("清理未使用记录");
    fetchMock.mockResolvedValueOnce(failureResponse(409, "PRODUCT_COUNTRY_IN_USE"));
    await wrapper.get(".api-client-form").trigger("submit");
    await flushPromises();

    const deletes = fetchMock.mock.calls.filter(([, init]) => init?.method === "DELETE");
    expect(deletes).toHaveLength(1);
    expect(deletes[0]?.[0]).toBe("/admin-api/countries/10?version=5&reason=%E6%B8%85%E7%90%86%E6%9C%AA%E4%BD%BF%E7%94%A8%E8%AE%B0%E5%BD%95");
    expect(wrapper.text()).toContain("已被 SKU 引用");
    expect(wrapper.find("[role='dialog']").exists()).toBe(true);
    wrapper.unmount();
  });
});

async function mountPage(resource: AdminCatalogResource) {
  const pinia = createPinia();
  setActivePinia(pinia);
  const auth = useAuthStore(pinia);
  auth.user = { id: "1", username: "AdminFixture", nickname: "管理测试", roles: ["USER", "ADMIN"] };
  auth.initialized = true;
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: "/:pathMatch(.*)*", component: EmptyView }] });
  await router.push(`/admin/catalog/${resource}`);
  await router.isReady();
  return mount(AdminCatalogView, { props: { resource }, global: { plugins: [pinia, router] } });
}

function page<T>(items: T[]) { return { items, page: "0", size: "20", totalElements: String(items.length), totalPages: items.length ? "1" : "0" }; }
function country(version = "1", countryCode = "CN", nameCn = "中国"): AdminCountryItem { return { id: "10", countryCode, dialCode: "+86", nameCn, nameEn: "China", iconUrl: null, sortNo: "0", status: "ACTIVE", version, createdAt: "2026-08-05T09:00:00", updatedAt: "2026-08-05T09:01:00" }; }
function service(version = "1"): AdminServiceItem { return { id: "11", serviceCode: "TELEGRAM", serviceName: "Telegram", platformName: "Telegram", description: null, iconUrl: null, sortNo: "0", status: "ACTIVE", version, createdAt: "2026-08-05T09:00:00", updatedAt: "2026-08-05T09:01:00" }; }
function sku(id = "20", skuCode = "SKU_CN_TELEGRAM"): AdminSkuItem { return { id, skuCode, countryId: "10", countryCode: "CN", countryName: "中国", serviceId: "11", serviceCode: "TELEGRAM", serviceName: "Telegram", operatorCode: "DEFAULT", salePrice: "1.2300", currency: "CNY", validitySeconds: "1200", dailyLimitPerUser: null, sortNo: "0", status: "ACTIVE", version: "1", createdAt: "2026-08-05T09:00:00", updatedAt: "2026-08-05T09:01:00" }; }
