<template>
  <AppShell title="我的订单">
    <header class="page-heading">
      <div>
        <p class="eyebrow">订单中心</p>
        <h1>我的订单</h1>
        <p>订单列表只做单次分页查询；动态状态请进入详情页查看。</p>
      </div>
      <RouterLink class="button button--primary" to="/products">创建订单</RouterLink>
    </header>

    <section class="panel filter-panel" aria-label="订单筛选">
      <form class="filter-grid filter-grid--orders" @submit.prevent="applyFilters">
        <div class="field">
          <label for="order-status">订单状态</label>
          <select id="order-status" v-model="status">
            <option value="">全部状态</option>
            <option v-for="item in ORDER_STATUSES" :key="item" :value="item">{{ statusLabel(item) }}</option>
          </select>
        </div>
        <div class="field">
          <label for="order-no">订单号</label>
          <input id="order-no" v-model="orderNo" maxlength="64" placeholder="精确订单号" />
        </div>
        <div class="field">
          <label for="order-keyword">关键词</label>
          <input id="order-keyword" v-model="keyword" maxlength="128" placeholder="商品、国家或服务" />
        </div>
        <div class="filter-actions">
          <button class="button button--secondary" type="button" :disabled="loading" @click="clearFilters">清空</button>
          <button class="button button--primary" type="submit" :disabled="loading">{{ loading ? "查询中…" : "查询订单" }}</button>
        </div>
      </form>
    </section>

    <ApiErrorAlert :error="error" />
    <PagedTable
      caption="我的订单"
      :items="page.items"
      :page="page.page"
      :total-elements="page.totalElements"
      :total-pages="page.totalPages"
      :loading="loading"
      empty-title="暂无订单"
      empty-description="可以前往商品目录创建第一笔订单。"
      :item-key="(item) => item.orderNo"
      @page-change="loadOrders"
    >
      <template #header>
        <tr>
          <th scope="col">订单</th>
          <th scope="col">商品</th>
          <th scope="col">金额</th>
          <th scope="col">状态</th>
          <th scope="col">创建时间</th>
          <th scope="col"><span class="sr-only">操作</span></th>
        </tr>
      </template>
      <template #row="{ item }">
        <td><code>{{ item.orderNo }}</code></td>
        <td>
          <strong class="table-primary">{{ item.skuName }}</strong>
          <small class="table-secondary">{{ item.countryCode }} / {{ item.serviceCode }}</small>
        </td>
        <td><MoneyText :amount="item.salePrice" :currency="item.currency" /></td>
        <td><StatusTag :status="item.status" /></td>
        <td><DateTimeText :value="item.createdAt" /></td>
        <td class="table-action"><RouterLink class="text-link" :to="`/orders/${encodeURIComponent(item.orderNo)}`">查看详情</RouterLink></td>
      </template>
    </PagedTable>
  </AppShell>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { RouterLink } from "vue-router";

import {
  ORDER_STATUSES,
  searchOrders,
  type OrderStatus,
  type OrderView,
} from "@/api/order";
import type { PageResult } from "@/api/types";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import MoneyText from "@/components/MoneyText.vue";
import PagedTable from "@/components/PagedTable.vue";
import StatusTag from "@/components/StatusTag.vue";
import AppShell from "@/layouts/AppShell.vue";

const EMPTY_PAGE: PageResult<OrderView> = {
  items: [],
  page: "0",
  size: "20",
  totalElements: "0",
  totalPages: "0",
};

const status = ref<"" | OrderStatus>("");
const orderNo = ref("");
const keyword = ref("");
const page = ref<PageResult<OrderView>>({ ...EMPTY_PAGE });
const loading = ref(false);
const error = ref<unknown>(null);
let activeRequest = 0;

onMounted(() => loadOrders(0));

async function loadOrders(targetPage: number): Promise<void> {
  const request = ++activeRequest;
  loading.value = true;
  error.value = null;
  try {
    const result = await searchOrders({
      status: status.value || undefined,
      orderNo: orderNo.value || undefined,
      keyword: keyword.value || undefined,
      page: targetPage,
      size: 20,
    });
    if (request === activeRequest) {
      page.value = result;
    }
  } catch (caught) {
    if (request === activeRequest) {
      error.value = caught;
    }
  } finally {
    if (request === activeRequest) {
      loading.value = false;
    }
  }
}

function applyFilters(): void {
  void loadOrders(0);
}

function clearFilters(): void {
  status.value = "";
  orderNo.value = "";
  keyword.value = "";
  void loadOrders(0);
}

function statusLabel(value: OrderStatus): string {
  return {
    CREATED: "已创建",
    ALLOCATING: "分配号码中",
    NUMBER_ALLOCATED: "已分配号码",
    WAITING_MESSAGE: "等待短信",
    MESSAGE_RECEIVED: "已收到短信",
    COMPLETED: "已完成",
    CANCELLED: "已取消",
    EXPIRED: "已过期",
    FAILED: "失败",
    REFUNDED: "已退款",
  }[value];
}
</script>
