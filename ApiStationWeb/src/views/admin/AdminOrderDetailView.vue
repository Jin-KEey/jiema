<template>
  <AppShell title="管理订单详情">
    <header class="page-heading"><div><p class="eyebrow">ADMIN 只读事实</p><h1>{{ order?.orderNo || "订单详情" }}</h1><p>详情和状态历史来自独立只读接口，不轮询、不改变订单或资金状态。</p></div><RouterLink class="button button--secondary" to="/admin/orders">返回订单列表</RouterLink></header>
    <AdminSectionNav />
    <ApiErrorAlert :error="error" />
    <section v-if="loading" class="panel api-client-state" role="status">正在读取订单…</section>
    <template v-else-if="order">
      <section class="order-summary-grid">
        <article class="panel order-summary-card order-summary-card--primary"><p class="eyebrow">订单金额</p><h2>{{ order.skuName }}</h2><div class="order-summary-card__amount"><MoneyText :amount="order.salePrice" :currency="order.currency" /><StatusTag :status="order.status" /></div><p>{{ order.countryCode }} · {{ order.serviceCode }}</p></article>
        <article class="panel order-facts-card"><div class="panel__heading"><div><p class="eyebrow">归属与版本</p><h2>订单事实</h2></div></div><dl class="detail-list"><div><dt>用户 ID</dt><dd>{{ order.userId }}</dd></div><div><dt>SKU ID</dt><dd>{{ order.productSkuId }}</dd></div><div><dt>version</dt><dd>{{ order.version }}</dd></div><div><dt>创建时间</dt><dd><DateTimeText :value="order.createdAt" /></dd></div><div><dt>过期时间</dt><dd><DateTimeText :value="order.expiresAt" /></dd></div><div><dt>完成时间</dt><dd><DateTimeText :value="order.completedAt" /></dd></div></dl></article>
      </section>
      <section class="order-history-section"><div class="panel__heading"><div><p class="eyebrow">独立事实</p><h2>状态历史</h2></div><span class="pill">只读</span></div><PagedTable caption="管理订单状态历史" :items="history.items" :page="history.page" :total-elements="history.totalElements" :total-pages="history.totalPages" :item-key="(_, index) => String(index)" @page-change="loadHistory"><template #header><tr><th>流转</th><th>原因</th><th>操作方</th><th>Trace</th><th>时间</th></tr></template><template #row="{ item }"><td>{{ item.fromStatus || "初始" }} → {{ item.toStatus }}</td><td><strong class="table-primary">{{ item.reasonCode }}</strong><span class="table-secondary">{{ item.reasonMessage || "—" }}</span></td><td>{{ item.operatorType }}<span v-if="item.operatorId" class="table-secondary">{{ item.operatorId }}</span></td><td><code>{{ item.traceId || "—" }}</code></td><td><DateTimeText :value="item.createdAt" /></td></template></PagedTable></section>
    </template>
  </AppShell>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { RouterLink, useRoute } from "vue-router";

import { getAdminOrder, getAdminOrderHistory, type AdminOrderHistoryPage } from "@/api/admin";
import type { OrderView } from "@/api/order";
import AdminSectionNav from "@/components/AdminSectionNav.vue";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import MoneyText from "@/components/MoneyText.vue";
import PagedTable from "@/components/PagedTable.vue";
import StatusTag from "@/components/StatusTag.vue";
import AppShell from "@/layouts/AppShell.vue";

const route = useRoute(); const orderNo = typeof route.params.orderNo === "string" ? route.params.orderNo : "";
const order = ref<OrderView | null>(null); const history = ref<AdminOrderHistoryPage>({ orderNo, items: [], page: "0", size: "20", totalElements: "0", totalPages: "0" }); const loading = ref(false); const error = ref<unknown>(null);
onMounted(() => void initialize());
async function initialize(): Promise<void> { loading.value = true; error.value = null; try { [order.value, history.value] = await Promise.all([getAdminOrder(orderNo), getAdminOrderHistory(orderNo, { page: 0, size: 20 })]); } catch (caught) { order.value = null; error.value = caught; } finally { loading.value = false; } }
async function loadHistory(page: number): Promise<void> { error.value = null; try { history.value = await getAdminOrderHistory(orderNo, { page, size: 20 }); } catch (caught) { error.value = caught; } }
</script>
