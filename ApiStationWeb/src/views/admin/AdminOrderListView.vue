<template>
  <AppShell title="管理订单">
    <header class="page-heading"><div><p class="eyebrow">ADMIN 只读事实</p><h1>全量订单</h1><p>仅查询订单及其既有状态；页面不提供强制完成、取消、退款或供应商操作。</p></div></header>
    <AdminSectionNav />
    <div v-if="validationMessage" class="alert alert--error" role="alert"><span class="alert__icon" aria-hidden="true">!</span><div><strong>{{ validationMessage }}</strong></div></div>
    <ApiErrorAlert :error="error" />
    <section class="panel filter-panel">
      <form class="filter-grid filter-grid--admin-orders" @submit.prevent="applyFilters">
        <div class="field"><label for="admin-order-user">用户 ID</label><input id="admin-order-user" v-model="userId" inputmode="numeric" /></div>
        <div class="field"><label for="admin-order-sku">SKU ID</label><input id="admin-order-sku" v-model="skuId" inputmode="numeric" /></div>
        <div class="field"><label for="admin-order-status">状态</label><select id="admin-order-status" v-model="status"><option value="">全部</option><option v-for="value in ORDER_STATUSES" :key="value" :value="value">{{ value }}</option></select></div>
        <div class="field"><label for="admin-order-no">订单号</label><input id="admin-order-no" v-model="orderNo" maxlength="64" /></div>
        <div class="field"><label for="admin-order-keyword">关键词</label><input id="admin-order-keyword" v-model="keyword" maxlength="128" /></div>
        <div class="field"><label for="admin-order-from">创建起始</label><input id="admin-order-from" v-model="createdFrom" type="datetime-local" /></div>
        <div class="field"><label for="admin-order-to">创建结束</label><input id="admin-order-to" v-model="createdTo" type="datetime-local" /></div>
        <div class="filter-actions"><button class="button button--secondary" type="button" @click="clearFilters">清除</button><button class="button button--primary" type="submit">查询</button></div>
      </form>
    </section>
    <PagedTable caption="全量订单" :items="result.items" :page="result.page" :total-elements="result.totalElements" :total-pages="result.totalPages" :loading="loading" :item-key="(item) => item.orderNo" @page-change="load">
      <template #header><tr><th>订单</th><th>用户 / SKU</th><th>金额</th><th>状态</th><th>创建时间</th><th class="table-action">操作</th></tr></template>
      <template #row="{ item }"><td><strong class="table-primary">{{ item.orderNo }}</strong><span class="table-secondary">{{ item.skuName }}</span></td><td><span class="table-primary">用户 {{ item.userId }}</span><span class="table-secondary">SKU {{ item.productSkuId }}</span></td><td><MoneyText :amount="item.salePrice" :currency="item.currency" /></td><td><StatusTag :status="item.status" /></td><td><DateTimeText :value="item.createdAt" /></td><td class="table-action"><RouterLink class="text-link" :to="`/admin/orders/${encodeURIComponent(item.orderNo)}`">查看详情</RouterLink></td></template>
    </PagedTable>
  </AppShell>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { RouterLink } from "vue-router";

import { searchAdminOrders } from "@/api/admin";
import { ORDER_STATUSES, type OrderStatus, type OrderView } from "@/api/order";
import type { PageResult } from "@/api/types";
import AdminSectionNav from "@/components/AdminSectionNav.vue";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import MoneyText from "@/components/MoneyText.vue";
import PagedTable from "@/components/PagedTable.vue";
import StatusTag from "@/components/StatusTag.vue";
import AppShell from "@/layouts/AppShell.vue";

const result = ref<PageResult<OrderView>>({ items: [], page: "0", size: "20", totalElements: "0", totalPages: "0" });
const loading = ref(false); const error = ref<unknown>(null); const validationMessage = ref("");
const userId = ref(""); const skuId = ref(""); const status = ref<"" | OrderStatus>(""); const orderNo = ref(""); const keyword = ref(""); const createdFrom = ref(""); const createdTo = ref("");
onMounted(() => void load(0));

function positiveId(value: string): string | undefined { const normalized = value.trim(); return /^\d+$/.test(normalized) && normalized !== "0" ? normalized : undefined; }
function applyFilters(): void {
  if ((userId.value.trim() && !positiveId(userId.value)) || (skuId.value.trim() && !positiveId(skuId.value))) { validationMessage.value = "用户 ID 和 SKU ID 必须为正整数字符串。"; return; }
  if (createdFrom.value && createdTo.value && createdFrom.value > createdTo.value) { validationMessage.value = "创建起始时间不能晚于结束时间。"; return; }
  validationMessage.value = ""; void load(0);
}
function clearFilters(): void { userId.value = ""; skuId.value = ""; status.value = ""; orderNo.value = ""; keyword.value = ""; createdFrom.value = ""; createdTo.value = ""; validationMessage.value = ""; void load(0); }
async function load(page = 0): Promise<void> {
  loading.value = true; error.value = null;
  try { result.value = await searchAdminOrders({ userId: positiveId(userId.value), skuId: positiveId(skuId.value), status: status.value || undefined, orderNo: orderNo.value.trim() || undefined, keyword: keyword.value.trim() || undefined, createdFrom: createdFrom.value || undefined, createdTo: createdTo.value || undefined, page, size: 20 }); }
  catch (caught) { error.value = caught; } finally { loading.value = false; }
}
</script>
