<template>
  <AppShell title="TEST 充值">
    <header class="page-heading">
      <div>
        <p class="eyebrow">钱包中心</p>
        <h1>TEST 充值</h1>
        <p>这里生成的是测试资金事实，不会连接银行卡、支付机构或真实充值渠道。</p>
      </div>
      <button class="button button--primary" type="button" :disabled="accountsLoading || !canRecharge" @click="openRecharge">
        创建 TEST 充值
      </button>
    </header>

    <WalletSectionNav />

    <div class="alert alert--warning test-channel-banner" role="note">
      <span class="alert__icon" aria-hidden="true">!</span>
      <div><strong>仅 TEST 渠道</strong><p>不是支付入口，不会发起扣款。生产页面不得把它包装成真实支付。</p></div>
    </div>
    <div v-if="successMessage" class="alert alert--success" role="status">
      <span class="alert__icon" aria-hidden="true">✓</span>
      <div><strong>{{ successMessage }}</strong></div>
    </div>
    <ApiErrorAlert :error="accountsError" />
    <div v-if="!accountsLoading && !accountsError && !canRecharge" class="panel inline-state inline-state--warning">
      <div><strong>没有可充值的活动账户</strong><p>请先开通账户；冻结账户不能执行 TEST 充值。</p></div>
      <RouterLink class="button button--secondary" to="/wallet">前往钱包账户</RouterLink>
    </div>

    <section class="panel filter-panel" aria-label="充值记录筛选">
      <form class="filter-grid" @submit.prevent="applyFilters">
        <div class="field">
          <label for="recharge-filter-currency">币种</label>
          <select id="recharge-filter-currency" v-model="currencyFilter">
            <option value="">全部币种</option>
            <option v-for="account in accounts" :key="account.id" :value="account.currency">{{ account.currency }}</option>
          </select>
        </div>
        <div class="field">
          <label for="recharge-filter-status">充值状态</label>
          <select id="recharge-filter-status" v-model="statusFilter">
            <option value="">全部状态</option>
            <option v-for="status in WALLET_RECHARGE_STATUSES" :key="status" :value="status">{{ rechargeStatusLabel(status) }}</option>
          </select>
        </div>
        <div class="filter-actions">
          <button class="button button--secondary" type="button" :disabled="loading" @click="clearFilters">清空</button>
          <button class="button button--primary" type="submit" :disabled="loading">{{ loading ? "查询中…" : "查询记录" }}</button>
        </div>
      </form>
    </section>

    <ApiErrorAlert :error="error" />
    <PagedTable
      caption="TEST 充值记录"
      :items="page.items"
      :page="page.page"
      :total-elements="page.totalElements"
      :total-pages="page.totalPages"
      :loading="loading"
      empty-title="暂无 TEST 充值记录"
      empty-description="可以调整筛选，或为活动账户创建一笔测试充值。"
      :item-key="(item) => item.rechargeNo"
      @page-change="loadRecharges"
    >
      <template #header>
        <tr>
          <th scope="col">充值单</th>
          <th scope="col">金额</th>
          <th scope="col">渠道</th>
          <th scope="col">状态</th>
          <th scope="col">创建时间</th>
          <th scope="col"><span class="sr-only">操作</span></th>
        </tr>
      </template>
      <template #row="{ item }">
        <td><code>{{ item.rechargeNo }}</code></td>
        <td><MoneyText :amount="item.amount" :currency="item.currency" /></td>
        <td><span class="channel-badge">TEST</span></td>
        <td><StatusTag :status="item.status" /></td>
        <td><DateTimeText :value="item.createdAt" /></td>
        <td class="table-action"><button class="text-button" type="button" @click="showRecharge(item.rechargeNo)">查看详情</button></td>
      </template>
    </PagedTable>

    <section v-if="selectedRecharge || detailLoading || detailError" class="panel wallet-record-detail" aria-live="polite">
      <header class="panel__heading">
        <div><p class="eyebrow">充值详情</p><h2>{{ selectedRecharge?.rechargeNo || "读取中" }}</h2></div>
        <button class="icon-button" type="button" aria-label="关闭充值详情" @click="closeDetail">×</button>
      </header>
      <ApiErrorAlert :error="detailError" />
      <p v-if="detailLoading" role="status">正在读取充值详情…</p>
      <dl v-else-if="selectedRecharge" class="detail-list detail-list--record">
        <div><dt>渠道</dt><dd><span class="channel-badge">{{ selectedRecharge.channel }}</span></dd></div>
        <div><dt>状态</dt><dd><StatusTag :status="selectedRecharge.status" /></dd></div>
        <div><dt>金额</dt><dd><MoneyText :amount="selectedRecharge.amount" :currency="selectedRecharge.currency" /></dd></div>
        <div><dt>支付时间</dt><dd><DateTimeText :value="selectedRecharge.paidAt" /></dd></div>
        <div><dt>外部交易号</dt><dd>{{ selectedRecharge.externalTradeNo || "—" }}</dd></div>
        <div><dt>备注</dt><dd>{{ selectedRecharge.remark || "—" }}</dd></div>
        <div><dt>最后更新</dt><dd><DateTimeText :value="selectedRecharge.updatedAt" /></dd></div>
      </dl>
    </section>

    <TestRechargeDialog
      :open="rechargeOpen"
      :accounts="accounts"
      :default-currency="preferredCurrency"
      :pending="rechargePending"
      :uncertain="rechargeUncertain"
      :error="rechargeError"
      @cancel="closeRecharge"
      @submit="submitRecharge"
    />
  </AppShell>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { RouterLink, useRoute } from "vue-router";

import { isApplicationError } from "@/api/errors";
import type { PageResult } from "@/api/types";
import {
  createTestRecharge,
  getRecharge,
  listWallets,
  searchRecharges,
  WALLET_RECHARGE_STATUSES,
  type WalletAccountItem,
  type WalletRechargeCreateRequest,
  type WalletRechargeItem,
  type WalletRechargeStatus,
} from "@/api/wallet";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import MoneyText from "@/components/MoneyText.vue";
import PagedTable from "@/components/PagedTable.vue";
import StatusTag from "@/components/StatusTag.vue";
import TestRechargeDialog from "@/components/TestRechargeDialog.vue";
import WalletSectionNav from "@/components/WalletSectionNav.vue";
import AppShell from "@/layouts/AppShell.vue";
import { normalizeCurrency } from "@/utils/validation";

const EMPTY_PAGE: PageResult<WalletRechargeItem> = {
  items: [],
  page: "0",
  size: "20",
  totalElements: "0",
  totalPages: "0",
};

const route = useRoute();
const preferredCurrency = normalizeCurrency(String(route.query.currency ?? "")) ?? "";
const accounts = ref<WalletAccountItem[]>([]);
const accountsLoading = ref(false);
const accountsError = ref<unknown>(null);
const currencyFilter = ref(preferredCurrency);
const statusFilter = ref<"" | WalletRechargeStatus>("");
const page = ref<PageResult<WalletRechargeItem>>({ ...EMPTY_PAGE });
const loading = ref(false);
const error = ref<unknown>(null);
const rechargeOpen = ref(false);
const rechargePending = ref(false);
const rechargeUncertain = ref(false);
const rechargeError = ref<unknown>(null);
const successMessage = ref("");
const selectedRecharge = ref<WalletRechargeItem | null>(null);
const detailLoading = ref(false);
const detailError = ref<unknown>(null);
const canRecharge = computed(() => accounts.value.some((account) => account.status === "ACTIVE"));
let listRequest = 0;
let detailRequest = 0;

onMounted(async () => {
  await Promise.all([loadAccounts(), loadRecharges(0)]);
});

async function loadAccounts(): Promise<void> {
  accountsLoading.value = true;
  accountsError.value = null;
  try {
    accounts.value = await listWallets();
  } catch (caught) {
    accountsError.value = caught;
  } finally {
    accountsLoading.value = false;
  }
}

async function loadRecharges(targetPage: number): Promise<void> {
  const request = ++listRequest;
  loading.value = true;
  error.value = null;
  try {
    const result = await searchRecharges({
      currency: currencyFilter.value || undefined,
      channel: "TEST",
      status: statusFilter.value || undefined,
      page: targetPage,
      size: 20,
    });
    if (request === listRequest) {
      page.value = result;
    }
  } catch (caught) {
    if (request === listRequest) {
      error.value = caught;
    }
  } finally {
    if (request === listRequest) {
      loading.value = false;
    }
  }
}

function applyFilters(): void {
  void loadRecharges(0);
}

function clearFilters(): void {
  currencyFilter.value = "";
  statusFilter.value = "";
  void loadRecharges(0);
}

function openRecharge(): void {
  rechargeError.value = null;
  rechargeUncertain.value = false;
  successMessage.value = "";
  rechargeOpen.value = true;
}

function closeRecharge(): void {
  if (!rechargePending.value) {
    rechargeOpen.value = false;
    rechargeError.value = null;
    rechargeUncertain.value = false;
  }
}

async function submitRecharge(request: WalletRechargeCreateRequest): Promise<void> {
  rechargePending.value = true;
  rechargeError.value = null;
  successMessage.value = "";
  try {
    const result = await createTestRecharge(request);
    rechargeOpen.value = false;
    rechargeUncertain.value = false;
    selectedRecharge.value = result;
    successMessage.value = `TEST 充值 ${result.rechargeNo} 已记录。`;
    currencyFilter.value = result.currency;
    await Promise.all([loadRecharges(0), loadAccounts()]);
  } catch (caught) {
    rechargeError.value = caught;
    rechargeUncertain.value =
      !isApplicationError(caught) || caught.status === 0 || caught.status >= 500;
  } finally {
    rechargePending.value = false;
  }
}

async function showRecharge(rechargeNo: string): Promise<void> {
  const request = ++detailRequest;
  detailLoading.value = true;
  detailError.value = null;
  selectedRecharge.value = null;
  try {
    const result = await getRecharge(rechargeNo);
    if (request === detailRequest) {
      selectedRecharge.value = result;
    }
  } catch (caught) {
    if (request === detailRequest) {
      detailError.value = caught;
    }
  } finally {
    if (request === detailRequest) {
      detailLoading.value = false;
    }
  }
}

function closeDetail(): void {
  detailRequest += 1;
  selectedRecharge.value = null;
  detailError.value = null;
  detailLoading.value = false;
}

function rechargeStatusLabel(status: WalletRechargeStatus): string {
  return {
    PENDING: "待处理",
    PAID: "已支付",
    CLOSED: "已关闭",
    FAILED: "失败",
  }[status];
}
</script>
