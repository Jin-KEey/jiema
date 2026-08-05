<template>
  <AppShell :title="pageTitle">
    <header class="page-heading">
      <div>
        <p class="eyebrow">ADMIN 资金事实</p>
        <h1>{{ pageTitle }}</h1>
        <p>{{ pageDescription }}</p>
      </div>
    </header>
    <AdminSectionNav />

    <div v-if="validationMessage" class="alert alert--error" role="alert">
      <span class="alert__icon" aria-hidden="true">!</span>
      <div><strong>{{ validationMessage }}</strong></div>
    </div>
    <div v-if="successMessage" class="alert alert--success" role="status">
      <span class="alert__icon" aria-hidden="true">✓</span>
      <div><strong>{{ successMessage }}</strong></div>
    </div>
    <div v-if="reconciliationNotice" class="alert alert--warning" role="status">
      <span class="alert__icon" aria-hidden="true">!</span>
      <div><strong>{{ reconciliationNotice.title }}</strong><p>{{ reconciliationNotice.detail }}</p></div>
    </div>
    <ApiErrorAlert :error="error" />

    <section class="panel filter-panel">
      <form class="filter-grid filter-grid--admin-wallet" @submit.prevent="applyFilters">
        <div class="field"><label for="admin-wallet-user">用户 ID</label><input id="admin-wallet-user" v-model="userId" inputmode="numeric" /></div>
        <div v-if="kind !== 'accounts'" class="field"><label for="admin-wallet-account">账户 ID</label><input id="admin-wallet-account" v-model="accountId" inputmode="numeric" /></div>
        <div class="field"><label for="admin-wallet-currency">币种</label><input id="admin-wallet-currency" v-model="currency" maxlength="3" placeholder="CNY" /></div>
        <template v-if="kind === 'accounts'">
          <div class="field"><label for="admin-wallet-status">状态</label><select id="admin-wallet-status" v-model="status"><option value="">全部</option><option v-for="value in WALLET_ACCOUNT_STATUSES" :key="value" :value="value">{{ value }}</option></select></div>
        </template>
        <template v-else-if="kind === 'recharges'">
          <div class="field"><label for="admin-wallet-channel">渠道</label><select id="admin-wallet-channel" v-model="channel"><option value="">全部</option><option value="TEST">TEST</option></select></div>
          <div class="field"><label for="admin-wallet-status">状态</label><select id="admin-wallet-status" v-model="status"><option value="">全部</option><option v-for="value in WALLET_RECHARGE_STATUSES" :key="value" :value="value">{{ value }}</option></select></div>
        </template>
        <template v-else>
          <div class="field"><label for="admin-wallet-type">类型</label><select id="admin-wallet-type" v-model="transactionType"><option value="">全部</option><option v-for="value in WALLET_TRANSACTION_TYPES" :key="value" :value="value">{{ value }}</option></select></div>
          <div class="field"><label for="admin-wallet-direction">方向</label><select id="admin-wallet-direction" v-model="direction"><option value="">全部</option><option v-for="value in WALLET_TRANSACTION_DIRECTIONS" :key="value" :value="value">{{ value }}</option></select></div>
          <div class="field"><label for="admin-wallet-biz-no">业务号</label><input id="admin-wallet-biz-no" v-model="bizNo" maxlength="64" /></div>
        </template>
        <div class="filter-actions"><button class="button button--secondary" type="button" @click="clearFilters">清除</button><button class="button button--primary" type="submit">查询</button></div>
      </form>
    </section>

    <PagedTable :caption="pageTitle" :items="result.items" :page="result.page" :total-elements="result.totalElements" :total-pages="result.totalPages" :loading="loading" :item-key="recordKey" @page-change="load">
      <template #header>
        <tr v-if="kind === 'accounts'"><th>账户</th><th>用户</th><th>余额</th><th>状态</th><th>更新时间</th><th class="table-action">操作</th></tr>
        <tr v-else-if="kind === 'recharges'"><th>充值单</th><th>用户 / 账户</th><th>金额</th><th>渠道 / 状态</th><th>创建时间</th><th class="table-action">操作</th></tr>
        <tr v-else><th>资金流水</th><th>用户 / 账户</th><th>类型 / 方向</th><th>金额</th><th>创建时间</th><th class="table-action">操作</th></tr>
      </template>
      <template #row="{ item }">
        <template v-if="kind === 'accounts'">
          <td><strong class="table-primary">账户 {{ asAccount(item).id }}</strong><span class="table-secondary">{{ asAccount(item).currency }} · v{{ asAccount(item).version }}</span></td>
          <td>{{ asAccount(item).userId }}</td>
          <td><span class="table-primary"><MoneyText :amount="asAccount(item).availableBalance" :currency="asAccount(item).currency" /></span><span class="table-secondary">冻结 <MoneyText :amount="asAccount(item).frozenBalance" :currency="asAccount(item).currency" /></span></td>
          <td><StatusTag :status="asAccount(item).status" /></td>
          <td><DateTimeText :value="asAccount(item).updatedAt" /></td>
          <td class="table-action"><button class="text-button" type="button" @click="openDetail(item)">详情</button><button class="text-button" type="button" @click="openStatus(asAccount(item))">状态管理</button></td>
        </template>
        <template v-else-if="kind === 'recharges'">
          <td><strong class="table-primary">{{ asRecharge(item).rechargeNo }}</strong><span class="table-secondary">ID {{ asRecharge(item).id }}</span></td>
          <td><span class="table-primary">用户 {{ asRecharge(item).userId }}</span><span class="table-secondary">账户 {{ asRecharge(item).accountId }}</span></td>
          <td><MoneyText :amount="asRecharge(item).amount" :currency="asRecharge(item).currency" /></td>
          <td><span class="table-primary">{{ asRecharge(item).channel }}</span><StatusTag :status="asRecharge(item).status" /></td>
          <td><DateTimeText :value="asRecharge(item).createdAt" /></td>
          <td class="table-action"><button class="text-button" type="button" @click="openDetail(item)">详情</button></td>
        </template>
        <template v-else>
          <td><strong class="table-primary">{{ asTransaction(item).transactionNo }}</strong><span class="table-secondary">业务号 {{ asTransaction(item).bizNo }}</span></td>
          <td><span class="table-primary">用户 {{ asTransaction(item).userId }}</span><span class="table-secondary">账户 {{ asTransaction(item).accountId }}</span></td>
          <td><span class="table-primary">{{ asTransaction(item).type }}</span><span class="table-secondary">{{ asTransaction(item).direction }}</span></td>
          <td><MoneyText :amount="asTransaction(item).amount" :currency="asTransaction(item).currency" /></td>
          <td><DateTimeText :value="asTransaction(item).createdAt" /></td>
          <td class="table-action"><button class="text-button" type="button" @click="openDetail(item)">详情</button></td>
        </template>
      </template>
    </PagedTable>

    <section v-if="detail" class="panel admin-detail-panel" aria-live="polite">
      <div class="panel__heading"><div><p class="eyebrow">服务端最新事实</p><h2>{{ detailTitle }}</h2></div><button class="icon-button" type="button" aria-label="关闭详情" @click="detail = null">×</button></div>
      <div v-if="kind === 'accounts'" class="admin-wallet-summary">
        <div><span>可用余额</span><MoneyText :amount="asAccount(detail).availableBalance" :currency="asAccount(detail).currency" /></div>
        <div><span>冻结余额</span><MoneyText :amount="asAccount(detail).frozenBalance" :currency="asAccount(detail).currency" /></div>
        <div><span>账户状态</span><StatusTag :status="asAccount(detail).status" /></div>
      </div>
      <div v-else-if="kind === 'recharges'" class="admin-wallet-summary">
        <div><span>充值金额</span><MoneyText :amount="asRecharge(detail).amount" :currency="asRecharge(detail).currency" /></div>
        <div><span>渠道</span><strong>{{ asRecharge(detail).channel }}</strong></div>
        <div><span>充值状态</span><StatusTag :status="asRecharge(detail).status" /></div>
      </div>
      <div v-else class="admin-wallet-summary">
        <div><span>变动金额</span><MoneyText :amount="asTransaction(detail).amount" :currency="asTransaction(detail).currency" /></div>
        <div><span>可用余额</span><strong>{{ asTransaction(detail).availableBefore }} → {{ asTransaction(detail).availableAfter }}</strong></div>
        <div><span>冻结余额</span><strong>{{ asTransaction(detail).frozenBefore }} → {{ asTransaction(detail).frozenAfter }}</strong></div>
      </div>
      <dl class="detail-list detail-list--record"><div v-for="fact in detailFacts" :key="fact.label"><dt>{{ fact.label }}</dt><dd>{{ fact.value }}</dd></div></dl>
    </section>

    <AdminEntityActionDialog :open="actionOpen" kind="status" :entity-name="actionItem ? `账户 ${actionItem.id}` : '钱包账户'" :current-status="actionItem?.status || ''" :statuses="actionStatuses" :pending="actionPending" :error="actionError" @cancel="closeAction" @confirm="handleStatus" />
  </AppShell>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";

import {
  changeAdminWalletStatus,
  getAdminRecharge,
  getAdminTransaction,
  getAdminWallet,
  searchAdminRecharges,
  searchAdminTransactions,
  searchAdminWallets,
} from "@/api/admin";
import { isOptimisticConflict, isUnknownMutationResult } from "@/api/errors";
import type { PageResult } from "@/api/types";
import {
  WALLET_ACCOUNT_STATUSES,
  WALLET_RECHARGE_STATUSES,
  WALLET_TRANSACTION_DIRECTIONS,
  WALLET_TRANSACTION_TYPES,
  type WalletAccountItem,
  type WalletRechargeItem,
  type WalletTransactionItem,
} from "@/api/wallet";
import AdminEntityActionDialog from "@/components/AdminEntityActionDialog.vue";
import AdminSectionNav from "@/components/AdminSectionNav.vue";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import MoneyText from "@/components/MoneyText.vue";
import PagedTable from "@/components/PagedTable.vue";
import StatusTag from "@/components/StatusTag.vue";
import AppShell from "@/layouts/AppShell.vue";

type AdminWalletKind = "accounts" | "recharges" | "transactions";
type WalletRecord = WalletAccountItem | WalletRechargeItem | WalletTransactionItem;

const props = defineProps<{ kind: AdminWalletKind }>();
const emptyResult = (): PageResult<WalletRecord> => ({ items: [], page: "0", size: "20", totalElements: "0", totalPages: "0" });
const result = ref<PageResult<WalletRecord>>(emptyResult());
const loading = ref(false);
const error = ref<unknown>(null);
const validationMessage = ref("");
const successMessage = ref("");
const reconciliationNotice = ref<{ title: string; detail: string } | null>(null);
const userId = ref("");
const accountId = ref("");
const currency = ref("");
const status = ref("");
const channel = ref("");
const transactionType = ref("");
const direction = ref("");
const bizNo = ref("");
const detail = ref<WalletRecord | null>(null);
const actionOpen = ref(false);
const actionItem = ref<WalletAccountItem | null>(null);
const actionPending = ref(false);
const actionError = ref<unknown>(null);

const pageTitle = computed(() => ({ accounts: "钱包账户", recharges: "充值单", transactions: "资金流水" })[props.kind]);
const pageDescription = computed(() => props.kind === "accounts"
  ? "查询所有钱包账户；仅提供带版本和原因的启用、冻结操作，不提供余额修改。"
  : props.kind === "recharges"
    ? "只读查询充值事实，不提供补单、退款、重放或 TEST 充值入口。"
    : "只读查询不可变资金流水，不提供调账、冲正、退款或重放入口。");
const actionStatuses = computed(() => WALLET_ACCOUNT_STATUSES.filter((value) => value !== actionItem.value?.status));
const detailTitle = computed(() => !detail.value ? "详情" : props.kind === "accounts" ? `账户 ${asAccount(detail.value).id}` : props.kind === "recharges" ? asRecharge(detail.value).rechargeNo : asTransaction(detail.value).transactionNo);
const detailFacts = computed(() => {
  if (!detail.value) return [];
  if (props.kind === "accounts") {
    const item = asAccount(detail.value);
    return [{ label: "账户 ID", value: item.id }, { label: "用户 ID", value: item.userId }, { label: "币种", value: item.currency }, { label: "version", value: item.version }, { label: "创建时间", value: item.createdAt }, { label: "更新时间", value: item.updatedAt }];
  }
  if (props.kind === "recharges") {
    const item = asRecharge(detail.value);
    return [{ label: "充值单号", value: item.rechargeNo }, { label: "用户 ID", value: item.userId }, { label: "账户 ID", value: item.accountId }, { label: "外部交易号", value: item.externalTradeNo ?? "—" }, { label: "支付时间", value: item.paidAt ?? "—" }, { label: "过期时间", value: item.expiresAt ?? "—" }, { label: "备注", value: item.remark ?? "—" }, { label: "version", value: item.version }, { label: "创建时间", value: item.createdAt }, { label: "更新时间", value: item.updatedAt }];
  }
  const item = asTransaction(detail.value);
  return [{ label: "流水号", value: item.transactionNo }, { label: "用户 ID", value: item.userId }, { label: "账户 ID", value: item.accountId }, { label: "类型", value: item.type }, { label: "方向", value: item.direction }, { label: "业务号", value: item.bizNo }, { label: "关联流水号", value: item.referenceTransactionNo ?? "—" }, { label: "备注", value: item.remark ?? "—" }, { label: "创建时间", value: item.createdAt }];
});

onMounted(() => void load(0));
watch(() => props.kind, () => { resetFilters(); result.value = emptyResult(); detail.value = null; void load(0); });

function positiveId(value: string): string | undefined { const normalized = value.trim(); return /^\d+$/.test(normalized) && normalized !== "0" ? normalized : undefined; }
function applyFilters(): void {
  if ((userId.value.trim() && !positiveId(userId.value)) || (accountId.value.trim() && !positiveId(accountId.value))) { validationMessage.value = "用户 ID 和账户 ID 必须为正整数字符串。"; return; }
  if (currency.value.trim() && !/^[A-Za-z]{3}$/.test(currency.value.trim())) { validationMessage.value = "币种必须为 3 位英文字母。"; return; }
  validationMessage.value = ""; void load(0);
}
function resetFilters(): void { userId.value = ""; accountId.value = ""; currency.value = ""; status.value = ""; channel.value = ""; transactionType.value = ""; direction.value = ""; bizNo.value = ""; validationMessage.value = ""; }
function clearFilters(): void { resetFilters(); void load(0); }
async function load(page = 0): Promise<void> {
  loading.value = true; error.value = null;
  const normalizedCurrency = currency.value.trim().toUpperCase() || undefined;
  try {
    if (props.kind === "accounts") result.value = await searchAdminWallets({ userId: positiveId(userId.value), currency: normalizedCurrency, status: status.value || undefined, page, size: 20 });
    else if (props.kind === "recharges") result.value = await searchAdminRecharges({ userId: positiveId(userId.value), accountId: positiveId(accountId.value), currency: normalizedCurrency, channel: channel.value || undefined, status: status.value || undefined, page, size: 20 });
    else result.value = await searchAdminTransactions({ userId: positiveId(userId.value), accountId: positiveId(accountId.value), currency: normalizedCurrency, type: transactionType.value || undefined, direction: direction.value || undefined, bizNo: bizNo.value.trim() || undefined, page, size: 20 });
  } catch (caught) { error.value = caught; } finally { loading.value = false; }
}
async function openDetail(item: WalletRecord): Promise<void> {
  error.value = null;
  try { detail.value = props.kind === "accounts" ? await getAdminWallet(asAccount(item).id) : props.kind === "recharges" ? await getAdminRecharge(asRecharge(item).rechargeNo) : await getAdminTransaction(asTransaction(item).transactionNo); }
  catch (caught) { detail.value = null; error.value = caught; }
}
async function openStatus(item: WalletAccountItem): Promise<void> {
  error.value = null; actionError.value = null; reconciliationNotice.value = null; successMessage.value = "";
  try { actionItem.value = await getAdminWallet(item.id); actionOpen.value = true; }
  catch (caught) { error.value = caught; }
}
function closeAction(): void { if (!actionPending.value) { actionOpen.value = false; actionItem.value = null; actionError.value = null; } }
async function handleStatus(value: { status?: string; reason: string }): Promise<void> {
  const item = actionItem.value;
  if (!item || actionPending.value || !value.status) return;
  actionPending.value = true; actionError.value = null;
  try {
    const saved = await changeAdminWalletStatus(item.id, { status: value.status as WalletAccountItem["status"], version: item.version, reason: value.reason });
    detail.value = saved; successMessage.value = `账户 ${saved.id} 状态已更新。`; actionOpen.value = false; actionItem.value = null; await load(0);
  } catch (caught) {
    if (isOptimisticConflict(caught) || isUnknownMutationResult(caught)) {
      actionOpen.value = false; actionItem.value = null;
      reconciliationNotice.value = { title: "账户状态结果需要重新确认", detail: "已读取最新账户事实且不会自动重放状态请求；请核对状态与 version 后显式决定。" };
      try { const [latest] = await Promise.all([getAdminWallet(item.id), load(0)]); detail.value = latest; } catch (readError) { error.value = readError; }
    } else actionError.value = caught;
  } finally { actionPending.value = false; }
}

function recordKey(item: WalletRecord): string { return "transactionNo" in item ? item.transactionNo : "rechargeNo" in item ? item.rechargeNo : item.id; }
function asAccount(item: WalletRecord): WalletAccountItem { return item as WalletAccountItem; }
function asRecharge(item: WalletRecord): WalletRechargeItem { return item as WalletRechargeItem; }
function asTransaction(item: WalletRecord): WalletTransactionItem { return item as WalletTransactionItem; }
</script>
