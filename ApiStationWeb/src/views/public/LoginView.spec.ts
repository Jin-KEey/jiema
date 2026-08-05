import { flushPromises, mount } from "@vue/test-utils";
import { createPinia, setActivePinia } from "pinia";
import { defineComponent } from "vue";
import {
  createMemoryHistory,
  createRouter,
  type Router,
} from "vue-router";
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

import LoginView from "./LoginView.vue";

const Placeholder = defineComponent({ template: "<div>目标页面</div>" });

function testRouter(): Router {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: "/login", component: LoginView },
      { path: "/register", component: Placeholder },
      { path: "/dashboard", component: Placeholder },
    ],
  });
}

beforeEach(() => {
  Object.values(authApi).forEach((mock) => mock.mockReset());
  authApi.fetchCsrfToken.mockResolvedValue({
    headerName: "X-CSRF-TOKEN",
    parameterName: "_csrf",
    token: "csrf-test-token",
  });
});

describe("LoginView", () => {
  it("validates locally before sending credentials", async () => {
    const pinia = createPinia();
    setActivePinia(pinia);
    const router = testRouter();
    await router.push("/login");
    await router.isReady();
    const wrapper = mount(LoginView, { global: { plugins: [pinia, router] } });

    await wrapper.get("form").trigger("submit");

    expect(wrapper.text()).toContain("请输入用户名");
    expect(wrapper.text()).toContain("请输入密码");
    expect(authApi.login).not.toHaveBeenCalled();
  });

  it("clears the password field after a rejected login", async () => {
    authApi.login.mockRejectedValue(
      new ApplicationError({ status: 401, code: "AUTH_LOGIN_FAILED" }),
    );
    const pinia = createPinia();
    setActivePinia(pinia);
    const router = testRouter();
    await router.push("/login");
    await router.isReady();
    const wrapper = mount(LoginView, { global: { plugins: [pinia, router] } });

    await wrapper.get<HTMLInputElement>("#username").setValue("User_123");
    await wrapper.get<HTMLInputElement>("#password").setValue("transient-value");
    await wrapper.get("form").trigger("submit");
    await flushPromises();

    expect(wrapper.text()).toContain("用户名或密码不正确");
    expect(wrapper.get<HTMLInputElement>("#password").element.value).toBe("");
    expect(authApi.fetchCsrfToken).not.toHaveBeenCalled();
  });

  it("refreshes CSRF and redirects after a successful login", async () => {
    authApi.login.mockResolvedValue({
      id: "1",
      username: "User_123",
      nickname: null,
      roles: ["USER"],
    });
    const pinia = createPinia();
    setActivePinia(pinia);
    const router = testRouter();
    await router.push("/login");
    await router.isReady();
    const wrapper = mount(LoginView, { global: { plugins: [pinia, router] } });

    await wrapper.get<HTMLInputElement>("#username").setValue("User_123");
    await wrapper.get<HTMLInputElement>("#password").setValue("transient-value");
    await wrapper.get("form").trigger("submit");
    await flushPromises();

    expect(authApi.fetchCsrfToken).toHaveBeenCalledOnce();
    expect(router.currentRoute.value.path).toBe("/dashboard");
  });
});
