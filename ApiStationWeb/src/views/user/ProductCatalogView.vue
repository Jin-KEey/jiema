<template>
  <AppShell title="商品目录">
    <header class="page-heading">
      <div>
        <p class="eyebrow">选择接码服务</p>
        <h1>商品目录</h1>
        <p>按国家和服务筛选当前可售商品，价格与有效期以提交时后端校验为准。</p>
      </div>
      <RouterLink class="button button--secondary" to="/orders">查看我的订单</RouterLink>
    </header>

    <section class="panel filter-panel" aria-label="商品筛选">
      <form class="filter-grid" @submit.prevent="applyFilters">
        <div class="field">
          <label for="catalog-country">国家或地区</label>
          <select id="catalog-country" v-model="countryId" :disabled="catalogLoading">
            <option value="">全部国家或地区</option>
            <option v-for="country in countries" :key="country.id" :value="country.id">
              {{ country.nameCn }}（{{ country.countryCode }}）
            </option>
          </select>
        </div>
        <div class="field">
          <label for="catalog-service">服务项目</label>
          <select id="catalog-service" v-model="serviceId" :disabled="catalogLoading">
            <option value="">全部服务</option>
            <option v-for="service in services" :key="service.id" :value="service.id">
              {{ service.serviceName }}
            </option>
          </select>
        </div>
        <div class="filter-actions">
          <button class="button button--secondary" type="button" :disabled="productsLoading" @click="clearFilters">
            清空
          </button>
          <button class="button button--primary" type="submit" :disabled="productsLoading">
            {{ productsLoading ? "查询中…" : "筛选商品" }}
          </button>
        </div>
      </form>
    </section>

    <ApiErrorAlert :error="catalogError || productsError" />

    <PagedTable
      caption="当前可售商品"
      :items="page.items"
      :page="page.page"
      :total-elements="page.totalElements"
      :total-pages="page.totalPages"
      :loading="catalogLoading || productsLoading"
      empty-title="没有匹配的可售商品"
      empty-description="可以调整国家或服务筛选后重试。"
      :item-key="(item) => item.id"
      @page-change="loadProducts"
    >
      <template #header>
        <tr>
          <th scope="col">国家 / 服务</th>
          <th scope="col">运营商</th>
          <th scope="col">有效期</th>
          <th scope="col">每日限额</th>
          <th scope="col">价格</th>
          <th scope="col"><span class="sr-only">操作</span></th>
        </tr>
      </template>
      <template #row="{ item }">
        <td>
          <strong class="table-primary">{{ item.countryName }} · {{ item.serviceName }}</strong>
          <small class="table-secondary">{{ item.countryCode }} / {{ item.serviceCode }}</small>
        </td>
        <td>{{ item.operatorCode || "自动匹配" }}</td>
        <td>{{ item.validitySeconds }} 秒</td>
        <td>{{ item.dailyLimitPerUser || "未单独限制" }}</td>
        <td><MoneyText :amount="item.salePrice" :currency="item.currency" /></td>
        <td class="table-action">
          <button class="button button--primary button--compact" type="button" @click="openOrder(item)">
            立即下单
          </button>
        </td>
      </template>
    </PagedTable>

    <OrderCreateDialog
      :open="selectedProduct !== null"
      :product="selectedProduct"
      :pending="orderPending"
      :uncertain="orderUncertain"
      :error="orderError"
      @cancel="closeOrder"
      @submit="submitOrder"
    />
  </AppShell>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { RouterLink, useRouter } from "vue-router";

import {
  listCountries,
  listServices,
  searchProducts,
  type CountryOption,
  type ProductItem,
  type ServiceOption,
} from "@/api/catalog";
import { isApplicationError } from "@/api/errors";
import { createOrder, type OrderCreateRequest } from "@/api/order";
import type { PageResult } from "@/api/types";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import MoneyText from "@/components/MoneyText.vue";
import OrderCreateDialog from "@/components/OrderCreateDialog.vue";
import PagedTable from "@/components/PagedTable.vue";
import AppShell from "@/layouts/AppShell.vue";

const EMPTY_PAGE: PageResult<ProductItem> = {
  items: [],
  page: "0",
  size: "20",
  totalElements: "0",
  totalPages: "0",
};

const router = useRouter();
const countries = ref<CountryOption[]>([]);
const services = ref<ServiceOption[]>([]);
const countryId = ref("");
const serviceId = ref("");
const page = ref<PageResult<ProductItem>>({ ...EMPTY_PAGE });
const catalogLoading = ref(true);
const productsLoading = ref(false);
const catalogError = ref<unknown>(null);
const productsError = ref<unknown>(null);
const selectedProduct = ref<ProductItem | null>(null);
const orderPending = ref(false);
const orderUncertain = ref(false);
const orderError = ref<unknown>(null);
let productRequest = 0;

onMounted(async () => {
  catalogLoading.value = true;
  catalogError.value = null;
  try {
    [countries.value, services.value] = await Promise.all([
      listCountries(),
      listServices(),
    ]);
  } catch (error) {
    catalogError.value = error;
  } finally {
    catalogLoading.value = false;
  }
  await loadProducts(0);
});

async function loadProducts(targetPage: number): Promise<void> {
  const request = ++productRequest;
  productsLoading.value = true;
  productsError.value = null;
  try {
    const result = await searchProducts({
      countryId: countryId.value || undefined,
      serviceId: serviceId.value || undefined,
      page: targetPage,
      size: 20,
    });
    if (request === productRequest) {
      page.value = result;
    }
  } catch (error) {
    if (request === productRequest) {
      productsError.value = error;
    }
  } finally {
    if (request === productRequest) {
      productsLoading.value = false;
    }
  }
}

function applyFilters(): void {
  void loadProducts(0);
}

function clearFilters(): void {
  countryId.value = "";
  serviceId.value = "";
  void loadProducts(0);
}

function openOrder(product: ProductItem): void {
  selectedProduct.value = product;
  orderError.value = null;
  orderUncertain.value = false;
}

function closeOrder(): void {
  if (!orderPending.value) {
    selectedProduct.value = null;
    orderError.value = null;
    orderUncertain.value = false;
  }
}

async function submitOrder(request: OrderCreateRequest): Promise<void> {
  orderPending.value = true;
  orderError.value = null;
  try {
    const created = await createOrder(request);
    selectedProduct.value = null;
    orderUncertain.value = false;
    await router.push({ name: "order-detail", params: { orderNo: created.orderNo } });
  } catch (error) {
    orderError.value = error;
    orderUncertain.value =
      !isApplicationError(error) || error.status === 0 || error.status >= 500;
  } finally {
    orderPending.value = false;
  }
}
</script>
