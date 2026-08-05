<template>
  <AppShell title="API Client 详情">
    <header class="page-heading">
      <div>
        <p class="eyebrow">本人凭据</p>
        <h1>{{ client?.clientName || "API Client 详情" }}</h1>
        <p>所有高风险写入都提交当前回读的 version、操作原因和当前密码；冲突或结果未知只刷新，不自动重放。</p>
      </div>
      <RouterLink class="button button--secondary" to="/api-clients">返回列表</RouterLink>
    </header>

    <div v-if="operationNotice" class="alert alert--warning" role="alert">
      <span class="alert__icon" aria-hidden="true">!</span><div><strong>{{ operationNotice.title }}</strong><p>{{ operationNotice.detail }}</p></div>
    </div>
    <div v-if="successMessage" class="alert alert--success" role="status">
      <span class="alert__icon" aria-hidden="true">✓</span><div><strong>{{ successMessage }}</strong></div>
    </div>
    <ApiErrorAlert :error="pageError" />

    <section v-if="loading" class="panel api-client-state" role="status">正在读取 API Client…</section>
    <section v-else-if="client" class="api-client-detail-grid">
      <article class="panel api-client-detail-card">
        <div class="panel__heading"><div><p class="eyebrow">基础事实</p><h2>Client 信息</h2></div><StatusTag :status="client.status" /></div>
        <dl class="detail-list">
          <div><dt>Client ID</dt><dd><code>{{ client.clientId }}</code></dd></div>
          <div><dt>限流</dt><dd>{{ client.rateLimitPerMinute }} / 分钟</dd></div>
          <div><dt>版本</dt><dd>{{ client.version }}</dd></div>
          <div><dt>创建时间</dt><dd><DateTimeText :value="client.createdAt" /></dd></div>
          <div><dt>Secret 最近轮换</dt><dd><DateTimeText :value="client.secretRotatedAt" /></dd></div>
          <div><dt>最近使用</dt><dd><DateTimeText :value="client.lastUsedAt" /></dd></div>
          <div><dt>过期时间</dt><dd><DateTimeText :value="client.expiresAt" /></dd></div>
        </dl>
      </article>

      <article class="panel api-client-detail-card">
        <div class="panel__heading"><div><p class="eyebrow">来源限制</p><h2>IP 白名单</h2></div><button class="button button--secondary button--compact" type="button" @click="openAction('whitelist')">编辑</button></div>
        <p v-if="!client.ipWhitelist.length" class="api-client-whitelist-empty">当前为空：允许任意来源 IP。建议生产 Client 配置最小必要网段。</p>
        <ul v-else class="api-client-whitelist"><li v-for="entry in client.ipWhitelist" :key="entry"><code>{{ entry }}</code></li></ul>
      </article>

      <article class="panel api-client-danger-zone">
        <div><p class="eyebrow eyebrow--danger">凭据操作</p><h2>高风险操作</h2><p>轮换会使旧 Secret 失效；禁用只对当前 Client 生效。</p></div>
        <div class="heading-actions">
          <button class="button button--secondary" type="button" @click="openAction('reset')">轮换 Secret</button>
          <button class="button button--danger" type="button" :disabled="client.status !== 'ACTIVE'" @click="openAction('disable')">禁用 Client</button>
        </div>
      </article>
    </section>

    <ApiClientActionDialog v-if="client" :open="actionOpen" :mode="actionMode" :client="client" :pending="actionPending" :error="actionError" @cancel="closeAction" @submit="handleAction" />
    <OneTimeSecretDialog ref="secretDialog" />
  </AppShell>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { RouterLink, useRoute } from "vue-router";

import {
  disableApiClient,
  getApiClient,
  resetApiClientSecret,
  updateApiClientIpWhitelist,
  type ApiClientActionMode,
  type ApiClientActionSubmission,
  type ApiClientItem,
} from "@/api/api-client";
import { isApplicationError, isUnknownMutationResult } from "@/api/errors";
import ApiClientActionDialog from "@/components/ApiClientActionDialog.vue";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import OneTimeSecretDialog from "@/components/OneTimeSecretDialog.vue";
import StatusTag from "@/components/StatusTag.vue";
import AppShell from "@/layouts/AppShell.vue";

const route = useRoute();
const clientId = typeof route.params.clientId === "string" ? route.params.clientId : "";
const client = ref<ApiClientItem | null>(null);
const loading = ref(false);
const pageError = ref<unknown>(null);
const successMessage = ref("");
const operationNotice = ref<{ title: string; detail: string } | null>(null);
const actionOpen = ref(false);
const actionMode = ref<ApiClientActionMode>("reset");
const actionPending = ref(false);
const actionError = ref<unknown>(null);
const secretDialog = ref<InstanceType<typeof OneTimeSecretDialog> | null>(null);

onMounted(() => void load());

async function load(): Promise<void> {
  loading.value = true;
  pageError.value = null;
  try {
    client.value = await getApiClient(clientId);
  } catch (error) {
    client.value = null;
    pageError.value = error;
  } finally {
    loading.value = false;
  }
}

function openAction(mode: ApiClientActionMode): void {
  actionMode.value = mode;
  actionError.value = null;
  successMessage.value = "";
  operationNotice.value = null;
  actionOpen.value = true;
}
function closeAction(): void { if (!actionPending.value) { actionOpen.value = false; actionError.value = null; } }

async function handleAction(request: ApiClientActionSubmission): Promise<void> {
  if (!client.value || actionPending.value) return;
  const mode = actionMode.value;
  actionPending.value = true;
  actionError.value = null;
  try {
    if (mode === "reset") {
      const issued = await resetApiClientSecret(clientId, request);
      client.value = issued.client;
      actionOpen.value = false;
      successMessage.value = "Client Secret 已轮换。";
      secretDialog.value?.show({ clientName: issued.client.clientName, clientId: issued.client.clientId, clientSecret: issued.clientSecret });
    } else if (mode === "disable") {
      client.value = await disableApiClient(clientId, request);
      actionOpen.value = false;
      successMessage.value = "API Client 已禁用。";
    } else {
      client.value = await updateApiClientIpWhitelist(clientId, { ...request, ipWhitelist: request.ipWhitelist ?? [] });
      actionOpen.value = false;
      successMessage.value = "IP 白名单已按后端规范值更新。";
    }
  } catch (error) {
    const conflict = isApplicationError(error) && error.status === 409;
    if (conflict || isUnknownMutationResult(error)) {
      actionOpen.value = false;
      operationNotice.value = conflict
        ? { title: "检测到并发修改", detail: "已重新读取最新详情。请核对 version 和状态后，再显式打开操作窗口确认。" }
        : { title: "操作结果尚未确认", detail: mode === "reset" ? "已重新读取最新详情且不会自动轮换。若新 Secret 未能保存，请核对轮换时间和 version 后显式再次轮换。" : "已重新读取最新详情且不会自动重放。请核对状态和 version 后显式决定是否再次操作。" };
      await load();
    } else {
      actionError.value = error;
    }
  } finally {
    actionPending.value = false;
  }
}
</script>
