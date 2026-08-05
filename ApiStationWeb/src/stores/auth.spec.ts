import { createPinia, setActivePinia } from "pinia";
import { beforeEach, describe, expect, it, vi } from "vitest";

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

import { readCsrfToken } from "@/api/csrf-vault";

import { useAuthStore } from "./auth";

const user = {
  id: "9223372036854775807",
  username: "User_123",
  nickname: "测试用户",
  roles: ["USER"],
};

beforeEach(() => {
  setActivePinia(createPinia());
  Object.values(authApi).forEach((mock) => mock.mockReset());
  authApi.fetchCsrfToken.mockResolvedValue({
    headerName: "X-CSRF-TOKEN",
    parameterName: "_csrf",
    token: "csrf-test-token",
  });
});

describe("auth store", () => {
  it("bootstraps the server session and then obtains a fresh CSRF token", async () => {
    authApi.currentUser.mockResolvedValue(user);
    const store = useAuthStore();

    await store.bootstrap();

    expect(store.user).toEqual(user);
    expect(store.authenticated).toBe(true);
    expect(authApi.currentUser).toHaveBeenCalledOnce();
    expect(authApi.fetchCsrfToken).toHaveBeenCalledOnce();
    expect(readCsrfToken()).toEqual({
      headerName: "X-CSRF-TOKEN",
      token: "csrf-test-token",
    });
  });

  it("treats a 401 bootstrap response as an anonymous session", async () => {
    authApi.currentUser.mockRejectedValue(
      new ApplicationError({ status: 401, code: "COMMON_UNAUTHORIZED" }),
    );
    const store = useAuthStore();

    await store.bootstrap();

    expect(store.initialized).toBe(true);
    expect(store.authenticated).toBe(false);
    expect(authApi.fetchCsrfToken).not.toHaveBeenCalled();
  });

  it("refreshes CSRF after login changes the session id", async () => {
    authApi.login.mockResolvedValue(user);
    const store = useAuthStore();

    await store.login({ username: "User_123", password: "transient-value" });

    expect(store.user).toEqual(user);
    expect(authApi.fetchCsrfToken).toHaveBeenCalledOnce();
  });

  it("clears any previous local session when login receives 401", async () => {
    authApi.login.mockRejectedValue(
      new ApplicationError({ status: 401, code: "AUTH_LOGIN_FAILED" }),
    );
    const store = useAuthStore();
    store.user = user;
    store.initialized = true;

    await expect(
      store.login({ username: "User_123", password: "transient-value" }),
    ).rejects.toMatchObject({ status: 401 });

    expect(store.user).toBeNull();
    expect(readCsrfToken()).toBeNull();
  });

  it("clears the local user and CSRF token after password change", async () => {
    authApi.currentUser.mockResolvedValue(user);
    authApi.changePassword.mockResolvedValue(null);
    const store = useAuthStore();
    await store.bootstrap();

    await store.changePassword({
      currentPassword: "transient-current",
      newPassword: "transient-new",
    });

    expect(authApi.changePassword).toHaveBeenCalledOnce();
    expect(store.user).toBeNull();
    expect(readCsrfToken()).toBeNull();
  });
});
