import { setActivePinia } from "pinia";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createMemoryHistory } from "vue-router";

import { ApplicationError } from "@/api/errors";

const authApi = vi.hoisted(() => ({
  login: vi.fn(),
  register: vi.fn(),
  currentUser: vi.fn(),
  fetchCsrfToken: vi.fn(),
  logout: vi.fn(),
  changePassword: vi.fn(),
}));

vi.mock("@/api/auth", () => authApi);

import { useAuthStore } from "@/stores/auth";
import { pinia } from "@/stores/pinia";

import { createAppRouter } from "./index";

beforeEach(() => {
  setActivePinia(pinia);
  Object.values(authApi).forEach((mock) => mock.mockReset());
  const store = useAuthStore(pinia);
  store.user = null;
  store.initialized = true;
});

describe("router security guards", () => {
  it("redirects an anonymous user to login with an internal destination", async () => {
    const router = createAppRouter(createMemoryHistory());
    await router.push("/settings/security");

    expect(router.currentRoute.value.name).toBe("login");
    expect(router.currentRoute.value.query.redirect).toBe("/settings/security");
  });

  it("prevents a normal user from entering the admin route", async () => {
    const store = useAuthStore(pinia);
    store.user = {
      id: "1",
      username: "User_123",
      nickname: null,
      roles: ["USER"],
    };
    const router = createAppRouter(createMemoryHistory());
    await router.push("/admin");

    expect(router.currentRoute.value.name).toBe("forbidden");
  });

  it("allows an ADMIN session to enter the admin route", async () => {
    const store = useAuthStore(pinia);
    store.user = {
      id: "2",
      username: "Admin_1",
      nickname: "管理员",
      roles: ["USER", "ADMIN"],
    };
    const router = createAppRouter(createMemoryHistory());
    await router.push("/admin");

    expect(router.currentRoute.value.name).toBe("admin-home");
    expect(document.title).toBe("管理后台 · ApiStation");
  });

  it("protects every management business page with the ADMIN role", async () => {
    const store = useAuthStore(pinia);
    store.user = { id: "2", username: "Admin_1", nickname: null, roles: ["ADMIN"] };
    const router = createAppRouter(createMemoryHistory());
    const routes = [
      ["/admin/catalog/countries", "admin-countries"],
      ["/admin/catalog/services", "admin-services"],
      ["/admin/catalog/skus", "admin-skus"],
      ["/admin/orders", "admin-orders"],
      ["/admin/orders/SO_SYNTHETIC_001", "admin-order-detail"],
      ["/admin/wallet/accounts", "admin-wallet-accounts"],
      ["/admin/wallet/recharges", "admin-wallet-recharges"],
      ["/admin/wallet/transactions", "admin-wallet-transactions"],
      ["/admin/risk/rate-limits", "admin-risk-rate-limits"],
      ["/admin/risk/blacklists", "admin-risk-blacklists"],
      ["/admin/risk/events", "admin-risk-events"],
      ["/admin/audit/operations", "admin-operation-audits"],
      ["/admin/providers/luban/reconciliations", "admin-luban-reconciliations"],
    ] as const;
    for (const [path, name] of routes) {
      await router.push(path);
      expect(router.currentRoute.value.name).toBe(name);
    }

    store.user = { id: "3", username: "User_Only", nickname: null, roles: ["USER"] };
    await router.push("/admin/wallet/accounts");
    expect(router.currentRoute.value.name).toBe("forbidden");
  });

  it("allows an authenticated user to enter product and owned-order routes", async () => {
    const store = useAuthStore(pinia);
    store.user = {
      id: "3",
      username: "User_456",
      nickname: null,
      roles: ["USER"],
    };
    const router = createAppRouter(createMemoryHistory());

    await router.push("/products");
    expect(router.currentRoute.value.name).toBe("products");
    await router.push("/orders/SO_SYNTHETIC_001");
    expect(router.currentRoute.value.name).toBe("order-detail");
  });

  it("protects all wallet routes with the authenticated website session", async () => {
    const store = useAuthStore(pinia);
    store.user = {
      id: "4",
      username: "WalletUser_1",
      nickname: null,
      roles: ["USER"],
    };
    const router = createAppRouter(createMemoryHistory());

    await router.push("/wallet");
    expect(router.currentRoute.value.name).toBe("wallet");
    await router.push("/wallet/recharges");
    expect(router.currentRoute.value.name).toBe("wallet-recharges");
    await router.push("/wallet/transactions");
    expect(router.currentRoute.value.name).toBe("wallet-transactions");
  });

  it("protects API Client list and owned-detail routes with the website session", async () => {
    const store = useAuthStore(pinia);
    store.user = { id: "5", username: "ClientUser_1", nickname: null, roles: ["USER"] };
    const router = createAppRouter(createMemoryHistory());

    await router.push("/api-clients");
    expect(router.currentRoute.value.name).toBe("api-clients");
    await router.push("/api-clients/client_fixture_001");
    expect(router.currentRoute.value.name).toBe("api-client-detail");
  });

  it("uses a stable safe reason when session bootstrap cannot reach the service", async () => {
    authApi.currentUser.mockRejectedValue(
      new ApplicationError({ status: 0, code: "NETWORK_UNAVAILABLE" }),
    );
    const store = useAuthStore(pinia);
    store.initialized = false;
    const router = createAppRouter(createMemoryHistory());
    await router.push("/dashboard");

    expect(router.currentRoute.value.name).toBe("service-unavailable");
    expect(router.currentRoute.value.query.reason).toBe("NETWORK_UNAVAILABLE");
  });
});
