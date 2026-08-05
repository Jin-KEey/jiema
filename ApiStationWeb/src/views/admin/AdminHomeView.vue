<template>
  <AppShell title="管理后台">
    <div class="page-heading">
      <div>
        <p class="eyebrow">ADMIN 专属区域</p>
        <h1>管理控制台</h1>
        <p>你的管理员身份已经由后端会话确认。业务、风控和审计事实均按后端 ADMIN 权限边界独立接入。</p>
      </div>
      <span class="role-badge">ADMIN</span>
    </div>

    <AdminSectionNav />
    <section class="admin-module-grid">
      <component :is="module.to ? RouterLink : 'article'" v-for="module in modules" :key="module.title" class="panel module-card" :class="{ 'module-card--link': module.to }" :to="module.to">
        <span aria-hidden="true">{{ module.icon }}</span>
        <div>
          <h2>{{ module.title }}</h2>
          <p>{{ module.description }}</p>
        </div>
        <small>{{ module.stage }}</small>
      </component>
    </section>
  </AppShell>
</template>

<script setup lang="ts">
import { RouterLink } from "vue-router";

import AdminSectionNav from "@/components/AdminSectionNav.vue";
import { lubanReconciliationEnabled } from "@/config/features";
import AppShell from "@/layouts/AppShell.vue";

const modules = Object.freeze([
  { icon: "▦", title: "商品目录", description: "国家、服务和 SKU 管理", stage: "WEB-006", to: "/admin/catalog/countries" },
  { icon: "◇", title: "订单中心", description: "全量订单与状态历史查询", stage: "WEB-006", to: "/admin/orders" },
  { icon: "◎", title: "钱包管理", description: "账户状态、充值单和资金流水", stage: "WEB-006", to: "/admin/wallet/accounts" },
  { icon: "△", title: "风控中心", description: "限流、黑名单和风险事件", stage: "WEB-007", to: "/admin/risk/rate-limits" },
  { icon: "≡", title: "操作审计", description: "管理员行为的独立事实记录", stage: "WEB-007", to: "/admin/audit/operations" },
  ...(lubanReconciliationEnabled ? [{ icon: "↔", title: "鲁班对账", description: "条件启用的只读关联事实", stage: "WEB-007", to: "/admin/providers/luban/reconciliations" }] : []),
]);
</script>
