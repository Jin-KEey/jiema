<template>
  <nav class="admin-section-nav" aria-label="管理后台导航">
    <RouterLink to="/admin" exact-active-class="is-active">总览</RouterLink>
    <RouterLink to="/admin/catalog/countries" exact-active-class="is-active">国家</RouterLink>
    <RouterLink to="/admin/catalog/services" exact-active-class="is-active">服务</RouterLink>
    <RouterLink to="/admin/catalog/skus" exact-active-class="is-active">SKU</RouterLink>
    <RouterLink to="/admin/orders" exact-active-class="is-active">订单</RouterLink>
    <RouterLink to="/admin/wallet/accounts" exact-active-class="is-active">钱包账户</RouterLink>
    <RouterLink to="/admin/wallet/recharges" exact-active-class="is-active">充值单</RouterLink>
    <RouterLink to="/admin/wallet/transactions" exact-active-class="is-active">资金流水</RouterLink>
    <RouterLink to="/admin/risk/rate-limits" exact-active-class="is-active">限流规则</RouterLink>
    <RouterLink to="/admin/risk/blacklists" exact-active-class="is-active">黑名单</RouterLink>
    <RouterLink to="/admin/risk/events" exact-active-class="is-active">风险事件</RouterLink>
    <RouterLink to="/admin/audit/operations" exact-active-class="is-active">操作审计</RouterLink>
    <RouterLink v-if="lubanReconciliationEnabled" to="/admin/providers/luban/reconciliations" exact-active-class="is-active">鲁班对账</RouterLink>
  </nav>
</template>

<script setup lang="ts">
import { RouterLink } from "vue-router";
import { lubanReconciliationEnabled } from "@/config/features";
</script>
