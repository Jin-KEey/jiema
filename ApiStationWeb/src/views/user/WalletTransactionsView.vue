<template>
  <AppShell title="资金流水">
    <header class="page-heading">
      <div>
        <p class="eyebrow">钱包中心</p>
        <h1>资金流水</h1>
        <p>这里只读展示后端追加的资金事实；页面不重算余额，也不提供调账、退款或冻结按钮。</p>
      </div>
    </header>

    <WalletSectionNav />
    <ApiErrorAlert :error="accountsError" />

    <section class="panel filter-panel" aria-label="资金流水筛选">
      <form class="filter-grid filter-grid--wallet-transactions" @submit.prevent="applyFilters">
        <div class="field">
          <label for="transaction-filter-currency">币种</label>
          <select id="transaction-filter-currency" v-model="currencyFilter">
            <option value="">全部币种</option>
            <option v-for="account in accounts" :key="account.id" :value="account.currency">{{ account.currency }}</option>
          </select>
        </div>
        <div class="field">
          <label for="transaction-filter-type">流水类型</label>
          <select id="transaction-filter-type" v-model="typeFilter">
            <option value="">全部类型</option>
            <option v-for="type in WALLET_TRANSACTION_TYPES" :key="type" :value="type">{{ transactionTypeLabel(type) }}</option>
          </select>
        </div>
        <div class="field">
          <label for="transaction-filter-direction">资金方向</label>
          <select id="transaction-filter-direction" v-model="directionFilter">
            <option value="">全部方向</option>
            <option v-for="direction in WALLET_TRANSACTION_DIRECTIONS" :key="direction" :value="direction">{{ transactionDirectionLabel(direction) }}</option>
          </select>
        </div>
        <div class="field">
          <label for="transaction-filter-biz-no">关联业务号</label>
          <input id="transaction-filter-biz-no" v-model="bizNoFilter" maxlength="64" placeholder="订单号或充值单号" />
        </div>
        <div class="filter-actions">
          <button class="button button--secondary" type="button" :disabled="loading" @click="clearFilters">清空</button>
          <button class="button button--primary" type="submit" :disabled="loading">{{ loading ? "查询中…" : "查询流水" }}</button>
        </div>
      </form>
    </section>

    <ApiErrorAlert :error="error" />
    <PagedTable
      caption="本人资金流水"
      :items="page.items"
      :page="page.page"
      :total-elements="page.totalElements"
      :total-pages="page.totalPages"
      :loading="loading"
      empty-title="暂无资金流水"
      empty-description="可以调整筛选条件；页面不会合成不存在的流水。"
      :item-key="(item) => item.transactionNo"
      @page-change="loadTransactions"
    >
      <template #header>
        <tr>
          <th scope="col">流水号</th>
          <th scope="col">类型 / 方向</th>
          <th scope="col">金额</th>
          <th scope="col">变动后余额</th>
          <th scope="col">时间</th>
          <th scope="col"><span class="sr-only">操作</span></th>
        </tr>
      </template>
      <template #row="{ item }">
        <td><code>{{ item.transactionNo }}</code></td>
        <td><strong class="table-primary">{{ transactionTypeLabel(item.type) }}</strong><small class="table-secondary">{{ transactionDirectionLabel(item.direction) }}</small></td>
        <td><MoneyText :amount="item.amount" :currency="item.currency" /></td>
        <td><strong class="table-primary">可用 <MoneyText :amount="item.availableAfter" :currency="item.currency" /></strong><small class="table-secondary">冻结 <MoneyText :amount="item.frozenAfter" :currency="item.currency" /></small></td>
        <td><DateTimeText :value="item.createdAt" /></td>
        <td class="table-action"><button class="text-button" type="button" @click="showTransaction(item.transactionNo)">查看详情</button></td>
      </template>
    </PagedTable>

    <section v-if="selectedTransaction || detailLoading || detailError" class="panel wallet-record-detail" aria-live="polite">
      <header class="panel__heading">
        <div><p class="eyebrow">流水详情</p><h2>{{ selectedTransaction?.transactionNo || "读取中" }}</h2></div>
        <button class="icon-button" type="button" aria-label="关闭流水详情" @click="closeDetail">×</button>
      </header>
      <ApiErrorAlert :error="detailError" />
      <p v-if="detailLoading" role="status">正在读取资金流水…</p>
      <template v-else-if="selectedTransaction">
        <div class="wallet-transaction-summary">
          <div><span>类型</span><strong>{{ transactionTypeLabel(selectedTransaction.type) }}</strong></div>
          <div><span>方向</span><strong>{{ transactionDirectionLabel(selectedTransaction.direction) }}</strong></div>
          <div><span>变动金额</span><MoneyText :amount="selectedTransaction.amount" :currency="selectedTransaction.currency" /></div>
        </div>
        <dl class="detail-list detail-list--record">
          <div><dt>可用余额</dt><dd><MoneyText :amount="selectedTransaction.availableBefore" :currency="selectedTransaction.currency" /> → <MoneyText :amount="selectedTransaction.availableAfter" :currency="selectedTransaction.currency" /></dd></div>
          <div><dt>冻结余额</dt><dd><MoneyText :amount="selectedTransaction.frozenBefore" :currency="selectedTransaction.currency" /> → <MoneyText :amount="selectedTransaction.frozenAfter" :currency="selectedTransaction.currency" /></dd></div>
          <div><dt>关联业务号</dt><dd>{{ selectedTransaction.bizNo }}</dd></div>
          <div><dt>引用流水号</dt><dd>{{ selectedTransaction.referenceTransactionNo || "—" }}</dd></div>
          <div><dt>备注</dt><dd>{{ selectedTransaction.remark || "—" }}</dd></div>
          <div><dt>记录时间</dt><dd><DateTimeText :value="selectedTransaction.createdAt" /></dd></div>
        </dl>
      </template>
    </section>
  </AppShell>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { useRoute } from "vue-router";

import type { PageResult } from "@/api/types";
import {
  getTransaction,
  listWallets,
  searchTransactions,
  WALLET_TRANSACTION_DIRECTIONS,
  WALLET_TRANSACTION_TYPES,
  type WalletAccountItem,
  type WalletTransactionDirection,
  type WalletTransactionItem,
  type WalletTransactionType,
} from "@/api/wallet";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import MoneyText from "@/components/MoneyText.vue";
import PagedTable from "@/components/PagedTable.vue";
import WalletSectionNav from "@/components/WalletSectionNav.vue";
import AppShell from "@/layouts/AppShell.vue";
import { normalizeCurrency } from "@/utils/validation";

const EMPTY_PAGE: PageResult<WalletTransactionItem> = {
  items: [],
  page: "0",
  size: "20",
  totalElements: "0",
  totalPages: "0",
};

const route = useRoute();
const preferredCurrency = normalizeCurrency(String(route.query.currency ?? "")) ?? "";
const accounts = ref<WalletAccountItem[]>([]);
const accountsError = ref<unknown>(null);
const currencyFilter = ref(preferredCurrency);
const typeFilter = ref<"" | WalletTransactionType>("");
const directionFilter = ref<"" | WalletTransactionDirection>("");
const bizNoFilter = ref("");
const page = ref<PageResult<WalletTransactionItem>>({ ...EMPTY_PAGE });
const loading = ref(false);
const error = ref<unknown>(null);
const selectedTransaction = ref<WalletTransactionItem | null>(null);
const detailLoading = ref(false);
const detailError = ref<unknown>(null);
let listRequest = 0;
let detailRequest = 0;

onMounted(async () => {
  await Promise.all([loadAccounts(), loadTransactions(0)]);
});

async function loadAccounts(): Promise<void> {
  accountsError.value = null;
  try {
    accounts.value = await listWallets();
  } catch (caught) {
    accountsError.value = caught;
  }
}

async function loadTransactions(targetPage: number): Promise<void> {
  const request = ++listRequest;
  loading.value = true;
  error.value = null;
  try {
    const result = await searchTransactions({
      currency: currencyFilter.value || undefined,
      type: typeFilter.value || undefined,
      direction: directionFilter.value || undefined,
      bizNo: bizNoFilter.value || undefined,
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
  void loadTransactions(0);
}

function clearFilters(): void {
  currencyFilter.value = "";
  typeFilter.value = "";
  directionFilter.value = "";
  bizNoFilter.value = "";
  void loadTransactions(0);
}

async function showTransaction(transactionNo: string): Promise<void> {
  const request = ++detailRequest;
  detailLoading.value = true;
  detailError.value = null;
  selectedTransaction.value = null;
  try {
    const result = await getTransaction(transactionNo);
    if (request === detailRequest) {
      selectedTransaction.value = result;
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
  selectedTransaction.value = null;
  detailError.value = null;
  detailLoading.value = false;
}

function transactionTypeLabel(type: string): string {
  return ({
    RECHARGE: "充值",
    FREEZE: "冻结",
    DEBIT: "扣款",
    UNFREEZE: "解冻",
    REFUND: "退款",
    ADJUST: "调账",
  } as Readonly<Record<string, string>>)[type] ?? "未知类型";
}

function transactionDirectionLabel(direction: string): string {
  return ({
    IN: "可用余额增加",
    OUT: "可用余额减少",
    FREEZE: "转入冻结余额",
    UNFREEZE: "转回可用余额",
  } as Readonly<Record<string, string>>)[direction] ?? "未知方向";
}
</script>
