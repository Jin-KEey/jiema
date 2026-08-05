import { beforeEach, describe, expect, it, vi } from "vitest";

import { adminCountryApi, changeAdminWalletStatus } from "./admin";
import { createApiClient, searchApiClients } from "./api-client";
import { searchProducts } from "./catalog";
import { writeCsrfToken } from "./csrf-vault";
import { apiRequest } from "./http";
import { cancelOrder, createOrder } from "./order";
import { createTestRecharge } from "./wallet";
import {
  failureResponse,
  successResponse,
  SYNTHETIC_ONE_TIME_CLIENT,
  SYNTHETIC_PRODUCT_PAGE,
} from "@/tests/contract-fixtures";

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
  writeCsrfToken({ headerName: "X-FIXTURE-CSRF", token: "synthetic-csrf" });
});

describe("business API contracts", () => {
  it("queries catalog pages with zero-based pagination and lossless fields", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(SYNTHETIC_PRODUCT_PAGE));

    const result = await searchProducts({
      countryId: "9223372036854775807",
      serviceId: "9",
      page: 0,
      size: 20,
    });

    expect(result.items[0]).toEqual({
      id: "9223372036854775807",
      salePrice: "123456789012345.6789",
      updatedAt: null,
    });
    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      "/api/products?countryId=9223372036854775807&serviceId=9&page=0&size=20",
    );
  });

  it("serializes order IDs and versions as strings with dynamic CSRF", async () => {
    fetchMock.mockResolvedValueOnce(successResponse({ orderNo: "SO_FIXTURE" }, 201));
    await createOrder({
      skuId: "9223372036854775807",
      idempotencyKey: "fixture-order-action-1",
    });

    fetchMock.mockResolvedValueOnce(successResponse({ status: "CANCELLED" }));
    await cancelOrder("SO/FIXTURE", {
      version: "9223372036854775806",
      reason: "合成取消原因",
    });

    const createInit = fetchMock.mock.calls[0]?.[1];
    expect(createInit?.body).toBe(
      '{"skuId":"9223372036854775807","idempotencyKey":"fixture-order-action-1"}',
    );
    expect(new Headers(createInit?.headers).get("X-FIXTURE-CSRF")).toBe(
      "synthetic-csrf",
    );
    expect(fetchMock.mock.calls[1]?.[0]).toBe(
      "/api/orders/SO%2FFIXTURE/cancel",
    );
    expect(fetchMock.mock.calls[1]?.[1]?.body).toContain(
      '"version":"9223372036854775806"',
    );
  });

  it("keeps wallet amounts and admin optimistic-lock versions as strings", async () => {
    fetchMock.mockResolvedValueOnce(successResponse({ rechargeNo: "WR_FIXTURE" }, 201));
    await createTestRecharge({
      currency: "CNY",
      amount: "999999999999999.9999",
      idempotencyKey: "fixture-recharge-action-1",
    });

    fetchMock.mockResolvedValueOnce(successResponse({ status: "FROZEN" }));
    await changeAdminWalletStatus("9223372036854775807", {
      status: "FROZEN",
      version: "9223372036854775806",
      reason: "合成冻结原因",
    });

    expect(fetchMock.mock.calls[0]?.[1]?.body).toContain(
      '"amount":"999999999999999.9999"',
    );
    expect(fetchMock.mock.calls[1]?.[1]?.body).toContain(
      '"version":"9223372036854775806"',
    );
  });

  it("keeps one-time API client material in the explicit result only", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(SYNTHETIC_ONE_TIME_CLIENT, 201));

    const result = await createApiClient({
      clientName: "合成契约客户端",
      currentPassword: "synthetic-current-password",
    });

    expect(result.clientSecret).toBe("synthetic-one-time-value-for-tests");
    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/api-clients");

    fetchMock.mockResolvedValueOnce(
      successResponse({ items: [], page: "0", size: "20", totalElements: "0", totalPages: "0" }),
    );
    await searchApiClients({ keyword: "  ", page: 0 });
    expect(fetchMock.mock.calls[1]?.[0]).toBe(
      "/api/api-clients?page=0&size=20",
    );
  });

  it("encodes destructive admin query parameters and sends CSRF", async () => {
    fetchMock.mockResolvedValueOnce(successResponse(null));

    await adminCountryApi.delete("42", {
      version: "8",
      reason: "合成 删除/原因",
    });

    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      "/admin-api/countries/42?version=8&reason=%E5%90%88%E6%88%90+%E5%88%A0%E9%99%A4%2F%E5%8E%9F%E5%9B%A0",
    );
    const init = fetchMock.mock.calls[0]?.[1];
    expect(init?.method).toBe("DELETE");
    expect(new Headers(init?.headers).get("X-FIXTURE-CSRF")).toBe(
      "synthetic-csrf",
    );
  });
});

describe("shared error fixture matrix", () => {
  it.each([
    [400, "COMMON_VALIDATION_FAILED"],
    [401, "COMMON_UNAUTHORIZED"],
    [403, "COMMON_FORBIDDEN"],
    [404, "COMMON_RESOURCE_NOT_FOUND"],
    [409, "COMMON_CONFLICT"],
    [429, "RISK_RATE_LIMIT_EXCEEDED"],
    [500, "COMMON_INTERNAL_ERROR"],
    [503, "COMMON_SERVICE_UNAVAILABLE"],
  ])("preserves the controlled %i response without automatic replay", async (status, code) => {
    fetchMock.mockResolvedValueOnce(
      failureResponse(
        status,
        code,
        status === 400
          ? [{ field: "amount", message: "金额格式不正确" }]
          : [],
        status === 429 ? { "Retry-After": "9" } : {},
      ),
    );

    await expect(apiRequest("/api/products")).rejects.toMatchObject({
      status,
      code,
      retryAfter: status === 429 ? "9" : null,
    });
    expect(fetchMock).toHaveBeenCalledOnce();
  });
});
