import {
  createRouter,
  createWebHistory,
  type RouteLocationNormalized,
  type Router,
  type RouterHistory,
} from "vue-router";
import { nextTick } from "vue";

import { isApplicationError } from "@/api/errors";
import { useAuthStore } from "@/stores/auth";
import { pinia } from "@/stores/pinia";

declare module "vue-router" {
  interface RouteMeta {
    requiresAuth?: boolean;
    requiresAdmin?: boolean;
    guestOnly?: boolean;
    title?: string;
  }
}

function safeRedirect(value: unknown): string {
  if (
    typeof value === "string" &&
    value.startsWith("/") &&
    !value.startsWith("//")
  ) {
    return value;
  }
  return "/dashboard";
}

function installGuards(router: Router): void {
  router.beforeEach(async (to: RouteLocationNormalized) => {
    const auth = useAuthStore(pinia);
    try {
      await auth.bootstrap();
    } catch (error) {
      if (to.name !== "service-unavailable") {
        return {
          name: "service-unavailable",
          query: {
            from: to.fullPath,
            reason: isApplicationError(error)
              ? error.code
              : "CLIENT_SESSION_BOOTSTRAP_FAILED",
          },
        };
      }
      return true;
    }

    if (to.meta.guestOnly && auth.authenticated) {
      return safeRedirect(to.query.redirect);
    }
    if ((to.meta.requiresAuth || to.meta.requiresAdmin) && !auth.authenticated) {
      return { name: "login", query: { redirect: to.fullPath } };
    }
    if (to.meta.requiresAdmin && !auth.isAdmin) {
      return { name: "forbidden" };
    }
    return true;
  });

  router.afterEach(async (to, from) => {
    document.title = to.meta.title
      ? `${to.meta.title} · ApiStation`
      : "ApiStation";
    if (from.name) {
      await nextTick();
      document
        .querySelector<HTMLElement>("#main-content")
        ?.focus({ preventScroll: true });
    }
  });
}

export function createAppRouter(
  history: RouterHistory = createWebHistory(import.meta.env.BASE_URL),
): Router {
  const router = createRouter({
    history,
    scrollBehavior: () => ({ top: 0 }),
    routes: [
      {
        path: "/",
        redirect: "/dashboard",
      },
      {
        path: "/login",
        name: "login",
        component: () => import("@/views/public/LoginView.vue"),
        meta: { guestOnly: true, title: "登录" },
      },
      {
        path: "/register",
        name: "register",
        component: () => import("@/views/public/RegisterView.vue"),
        meta: { guestOnly: true, title: "注册" },
      },
      {
        path: "/dashboard",
        name: "dashboard",
        component: () => import("@/views/user/DashboardView.vue"),
        meta: { requiresAuth: true, title: "工作台" },
      },
      {
        path: "/products",
        name: "products",
        component: () => import("@/views/user/ProductCatalogView.vue"),
        meta: { requiresAuth: true, title: "商品目录" },
      },
      {
        path: "/orders",
        name: "orders",
        component: () => import("@/views/user/OrderListView.vue"),
        meta: { requiresAuth: true, title: "我的订单" },
      },
      {
        path: "/orders/:orderNo",
        name: "order-detail",
        component: () => import("@/views/user/OrderDetailView.vue"),
        meta: { requiresAuth: true, title: "订单详情" },
      },
      {
        path: "/wallet",
        name: "wallet",
        component: () => import("@/views/user/WalletAccountsView.vue"),
        meta: { requiresAuth: true, title: "钱包账户" },
      },
      {
        path: "/wallet/recharges",
        name: "wallet-recharges",
        component: () => import("@/views/user/WalletRechargesView.vue"),
        meta: { requiresAuth: true, title: "TEST 充值" },
      },
      {
        path: "/wallet/transactions",
        name: "wallet-transactions",
        component: () => import("@/views/user/WalletTransactionsView.vue"),
        meta: { requiresAuth: true, title: "资金流水" },
      },
      {
        path: "/api-clients",
        name: "api-clients",
        component: () => import("@/views/user/ApiClientListView.vue"),
        meta: { requiresAuth: true, title: "API Client" },
      },
      {
        path: "/api-clients/:clientId",
        name: "api-client-detail",
        component: () => import("@/views/user/ApiClientDetailView.vue"),
        meta: { requiresAuth: true, title: "API Client 详情" },
      },
      {
        path: "/settings/security",
        name: "security-settings",
        component: () => import("@/views/user/SecuritySettingsView.vue"),
        meta: { requiresAuth: true, title: "安全设置" },
      },
      {
        path: "/admin",
        name: "admin-home",
        component: () => import("@/views/admin/AdminHomeView.vue"),
        meta: { requiresAdmin: true, title: "管理后台" },
      },
      {
        path: "/admin/catalog/countries",
        name: "admin-countries",
        component: () => import("@/views/admin/AdminCatalogView.vue"),
        props: { resource: "countries" },
        meta: { requiresAdmin: true, title: "国家管理" },
      },
      {
        path: "/admin/catalog/services",
        name: "admin-services",
        component: () => import("@/views/admin/AdminCatalogView.vue"),
        props: { resource: "services" },
        meta: { requiresAdmin: true, title: "服务管理" },
      },
      {
        path: "/admin/catalog/skus",
        name: "admin-skus",
        component: () => import("@/views/admin/AdminCatalogView.vue"),
        props: { resource: "skus" },
        meta: { requiresAdmin: true, title: "SKU 管理" },
      },
      {
        path: "/admin/orders",
        name: "admin-orders",
        component: () => import("@/views/admin/AdminOrderListView.vue"),
        meta: { requiresAdmin: true, title: "管理订单" },
      },
      {
        path: "/admin/orders/:orderNo",
        name: "admin-order-detail",
        component: () => import("@/views/admin/AdminOrderDetailView.vue"),
        meta: { requiresAdmin: true, title: "管理订单详情" },
      },
      {
        path: "/admin/wallet/accounts",
        name: "admin-wallet-accounts",
        component: () => import("@/views/admin/AdminWalletView.vue"),
        props: { kind: "accounts" },
        meta: { requiresAdmin: true, title: "钱包账户管理" },
      },
      {
        path: "/admin/wallet/recharges",
        name: "admin-wallet-recharges",
        component: () => import("@/views/admin/AdminWalletView.vue"),
        props: { kind: "recharges" },
        meta: { requiresAdmin: true, title: "充值单管理" },
      },
      {
        path: "/admin/wallet/transactions",
        name: "admin-wallet-transactions",
        component: () => import("@/views/admin/AdminWalletView.vue"),
        props: { kind: "transactions" },
        meta: { requiresAdmin: true, title: "资金流水管理" },
      },
      {
        path: "/admin/risk/rate-limits",
        name: "admin-risk-rate-limits",
        component: () => import("@/views/admin/AdminRiskRuleView.vue"),
        props: { kind: "rate-limits" },
        meta: { requiresAdmin: true, title: "限流规则" },
      },
      {
        path: "/admin/risk/blacklists",
        name: "admin-risk-blacklists",
        component: () => import("@/views/admin/AdminRiskRuleView.vue"),
        props: { kind: "blacklists" },
        meta: { requiresAdmin: true, title: "黑名单规则" },
      },
      {
        path: "/admin/risk/events",
        name: "admin-risk-events",
        component: () => import("@/views/admin/AdminRiskEventView.vue"),
        meta: { requiresAdmin: true, title: "风险事件" },
      },
      {
        path: "/admin/audit/operations",
        name: "admin-operation-audits",
        component: () => import("@/views/admin/AdminAuditView.vue"),
        meta: { requiresAdmin: true, title: "操作审计" },
      },
      {
        path: "/admin/providers/luban/reconciliations",
        name: "admin-luban-reconciliations",
        component: () => import("@/views/admin/AdminLubanReconciliationView.vue"),
        meta: { requiresAdmin: true, title: "鲁班人工对账" },
      },
      {
        path: "/forbidden",
        name: "forbidden",
        component: () => import("@/views/system/ForbiddenView.vue"),
        meta: { requiresAuth: true, title: "无权访问" },
      },
      {
        path: "/service-unavailable",
        name: "service-unavailable",
        component: () => import("@/views/system/ServiceUnavailableView.vue"),
        meta: { title: "服务不可用" },
      },
      {
        path: "/:pathMatch(.*)*",
        name: "not-found",
        component: () => import("@/views/system/NotFoundView.vue"),
        meta: { title: "页面不存在" },
      },
    ],
  });
  installGuards(router);
  return router;
}

export const router = createAppRouter();
