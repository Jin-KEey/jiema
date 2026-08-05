<template>
  <AppShell title="开发者中心">
    <header class="page-heading">
      <div>
        <p class="eyebrow">凭据生命周期</p>
        <h1>API Client</h1>
        <p>只管理当前账号自己的 Client；浏览器不会使用 Secret 调用或代理 HMAC OpenAPI。</p>
      </div>
      <button class="button button--primary" type="button" @click="openCreate">创建 API Client</button>
    </header>

    <div v-if="successMessage" class="alert alert--success" role="status">
      <span class="alert__icon" aria-hidden="true">✓</span><div><strong>{{ successMessage }}</strong></div>
    </div>
    <div v-if="reconciliationNotice" class="alert alert--warning" role="alert">
      <span class="alert__icon" aria-hidden="true">!</span>
      <div><strong>创建结果尚未确认</strong><p>{{ reconciliationNotice }}</p></div>
    </div>
    <ApiErrorAlert :error="listError" />

    <section class="panel filter-panel" aria-label="API Client 筛选">
      <form class="filter-grid" @submit.prevent="applyFilters">
        <div class="field">
          <label for="api-client-keyword">关键词</label>
          <input id="api-client-keyword" v-model="keyword" maxlength="128" autocomplete="off" placeholder="名称或 Client ID" />
        </div>
        <div class="field">
          <label for="api-client-status">状态</label>
          <select id="api-client-status" v-model="status">
            <option value="">全部状态</option>
            <option value="ACTIVE">启用</option>
            <option value="DISABLED">已禁用</option>
            <option value="EXPIRED">已过期</option>
          </select>
        </div>
        <div class="filter-actions">
          <button class="button button--secondary" type="button" @click="clearFilters">清除</button>
          <button class="button button--primary" type="submit">查询</button>
        </div>
      </form>
    </section>

    <PagedTable
      caption="我的 API Client"
      :items="result.items"
      :page="result.page"
      :total-elements="result.totalElements"
      :total-pages="result.totalPages"
      :loading="loading"
      empty-title="还没有 API Client"
      empty-description="创建后请立即保存只展示一次的 Secret。"
      :item-key="(item) => item.clientId"
      @page-change="load"
    >
      <template #header><tr><th>客户端</th><th>状态</th><th>请求上限</th><th>最近使用</th><th class="table-action">操作</th></tr></template>
      <template #row="{ item }">
        <td><strong class="table-primary">{{ item.clientName }}</strong><code class="table-secondary">{{ item.clientId }}</code></td>
        <td><StatusTag :status="item.status" /></td>
        <td>{{ item.rateLimitPerMinute }} / 分钟</td>
        <td><DateTimeText :value="item.lastUsedAt" /></td>
        <td class="table-action"><RouterLink class="text-link" :to="`/api-clients/${encodeURIComponent(item.clientId)}`">查看详情</RouterLink></td>
      </template>
    </PagedTable>

    <ApiClientCreateDialog :open="createOpen" :pending="createPending" :error="createError" @cancel="closeCreate" @submit="handleCreate" />
    <OneTimeSecretDialog ref="secretDialog" />
  </AppShell>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { RouterLink } from "vue-router";

import {
  createApiClient,
  searchApiClients,
  type ApiClientCreateRequest,
  type ApiClientItem,
} from "@/api/api-client";
import { isUnknownMutationResult } from "@/api/errors";
import type { PageResult } from "@/api/types";
import ApiClientCreateDialog from "@/components/ApiClientCreateDialog.vue";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import OneTimeSecretDialog from "@/components/OneTimeSecretDialog.vue";
import PagedTable from "@/components/PagedTable.vue";
import StatusTag from "@/components/StatusTag.vue";
import AppShell from "@/layouts/AppShell.vue";

const emptyResult = (): PageResult<ApiClientItem> => ({ items: [], page: "0", size: "20", totalElements: "0", totalPages: "0" });
const result = ref(emptyResult());
const loading = ref(false);
const listError = ref<unknown>(null);
const keyword = ref("");
const status = ref<"" | ApiClientItem["status"]>("");
const createOpen = ref(false);
const createPending = ref(false);
const createError = ref<unknown>(null);
const successMessage = ref("");
const reconciliationNotice = ref("");
const secretDialog = ref<InstanceType<typeof OneTimeSecretDialog> | null>(null);

onMounted(() => void load(0));

async function load(page = 0): Promise<void> {
  loading.value = true;
  listError.value = null;
  try {
    result.value = await searchApiClients({ keyword: keyword.value.trim() || undefined, status: status.value || undefined, page, size: 20 });
  } catch (error) {
    listError.value = error;
  } finally {
    loading.value = false;
  }
}

function applyFilters(): void { void load(0); }
function clearFilters(): void { keyword.value = ""; status.value = ""; void load(0); }
function openCreate(): void { createError.value = null; reconciliationNotice.value = ""; successMessage.value = ""; createOpen.value = true; }
function closeCreate(): void { if (!createPending.value) { createOpen.value = false; createError.value = null; } }

async function handleCreate(request: ApiClientCreateRequest): Promise<void> {
  if (createPending.value) return;
  createPending.value = true;
  createError.value = null;
  reconciliationNotice.value = "";
  try {
    const issued = await createApiClient(request);
    createOpen.value = false;
    successMessage.value = `${issued.client.clientName} 已创建。`;
    await load(0);
    secretDialog.value?.show({ clientName: issued.client.clientName, clientId: issued.client.clientId, clientSecret: issued.clientSecret });
  } catch (error) {
    if (isUnknownMutationResult(error)) {
      createOpen.value = false;
      reconciliationNotice.value = "列表已重新查询。请按名称和 Client ID 人工核对，不要直接重复创建；若已创建但 Secret 丢失，请进入详情后显式轮换。";
      await load(0);
    } else {
      createError.value = error;
    }
  } finally {
    createPending.value = false;
  }
}
</script>
