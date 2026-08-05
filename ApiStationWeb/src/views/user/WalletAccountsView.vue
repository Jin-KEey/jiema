<template>
  <AppShell title="钱包中心">
    <header class="page-heading">
      <div>
        <p class="eyebrow">资金事实</p>
        <h1>钱包账户</h1>
        <p>余额、冻结金额和账户状态均直接来自后端；页面不会自行汇总或推算资金。</p>
      </div>
      <button class="button button--primary" type="button" @click="openForm = true">开通币种账户</button>
    </header>

    <WalletSectionNav />

    <div v-if="successMessage" class="alert alert--success" role="status">
      <span class="alert__icon" aria-hidden="true">✓</span>
      <div><strong>{{ successMessage }}</strong></div>
    </div>
    <ApiErrorAlert :error="accountsError" />

    <section v-if="openForm" class="panel wallet-open-panel" aria-labelledby="wallet-open-title">
      <div class="panel__heading">
        <div><p class="eyebrow">新账户</p><h2 id="wallet-open-title">按币种开户</h2></div>
        <button class="icon-button" type="button" aria-label="关闭开户表单" :disabled="openPending" @click="closeOpenForm">×</button>
      </div>
      <ApiErrorAlert :error="openError" />
      <form class="wallet-open-form" @submit.prevent="submitOpenWallet">
        <div class="field">
          <label for="wallet-currency">币种代码</label>
          <input
            id="wallet-currency"
            v-model="openCurrency"
            maxlength="3"
            autocomplete="off"
            placeholder="例如 CNY"
            :disabled="openPending"
            :aria-invalid="openCurrencyTouched && !normalizedOpenCurrency"
            @blur="openCurrencyTouched = true"
          />
          <p v-if="openCurrencyTouched && !normalizedOpenCurrency" class="field__error">请输入 3 位英文字母币种代码。</p>
          <p v-else-if="openFieldMessage" class="field__error">{{ openFieldMessage }}</p>
          <p v-else class="field__hint">提交时会去除首尾空白并转为大写。</p>
        </div>
        <div class="form-actions">
          <button class="button button--secondary" type="button" :disabled="openPending" @click="closeOpenForm">取消</button>
          <button class="button button--primary" type="submit" :disabled="openPending">{{ openPending ? "提交中…" : "确认开户" }}</button>
        </div>
      </form>
    </section>

    <section v-if="accountsLoading" class="panel detail-loading" role="status">正在加载钱包账户…</section>
    <section v-else-if="!accounts.length" class="panel wallet-empty-state">
      <span aria-hidden="true">◎</span>
      <h2>还没有钱包账户</h2>
      <p>请先开通所需币种账户；开户不会产生充值或支付。</p>
      <button class="button button--primary" type="button" @click="openForm = true">开通第一个账户</button>
    </section>
    <section v-else class="wallet-account-grid" aria-label="钱包账户列表">
      <article v-for="account in accounts" :key="account.id" class="panel wallet-account-card">
        <header>
          <div><p class="eyebrow">{{ account.currency }}</p><h2>{{ account.currency }} 账户</h2></div>
          <StatusTag :status="account.status" />
        </header>
        <dl>
          <div><dt>可用余额</dt><dd><MoneyText :amount="account.availableBalance" :currency="account.currency" /></dd></div>
          <div><dt>冻结余额</dt><dd><MoneyText :amount="account.frozenBalance" :currency="account.currency" /></dd></div>
          <div><dt>最后更新</dt><dd><DateTimeText :value="account.updatedAt" /></dd></div>
        </dl>
        <footer>
          <RouterLink :to="`/wallet/transactions?currency=${encodeURIComponent(account.currency)}`" class="text-link">查看流水</RouterLink>
          <RouterLink
            v-if="account.status === 'ACTIVE'"
            :to="`/wallet/recharges?currency=${encodeURIComponent(account.currency)}`"
            class="button button--secondary button--compact"
          >
            TEST 充值
          </RouterLink>
          <span v-else class="wallet-account-card__notice">冻结账户不可充值</span>
        </footer>
      </article>
    </section>
  </AppShell>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { RouterLink } from "vue-router";

import { isApplicationError } from "@/api/errors";
import {
  listWallets,
  openWallet,
  type WalletAccountItem,
} from "@/api/wallet";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import MoneyText from "@/components/MoneyText.vue";
import StatusTag from "@/components/StatusTag.vue";
import WalletSectionNav from "@/components/WalletSectionNav.vue";
import AppShell from "@/layouts/AppShell.vue";
import { normalizeCurrency } from "@/utils/validation";

const accounts = ref<WalletAccountItem[]>([]);
const accountsLoading = ref(false);
const accountsError = ref<unknown>(null);
const openForm = ref(false);
const openCurrency = ref("");
const openCurrencyTouched = ref(false);
const openPending = ref(false);
const openError = ref<unknown>(null);
const successMessage = ref("");
let accountsRequest = 0;

const normalizedOpenCurrency = computed(() => normalizeCurrency(openCurrency.value));
const openFieldMessage = computed(() =>
  isApplicationError(openError.value)
    ? openError.value.fieldMessage("currency")
    : null,
);

onMounted(loadAccounts);

async function loadAccounts(): Promise<WalletAccountItem[] | null> {
  const request = ++accountsRequest;
  accountsLoading.value = true;
  accountsError.value = null;
  try {
    const result = await listWallets();
    if (request === accountsRequest) {
      accounts.value = result;
      return result;
    }
  } catch (error) {
    if (request === accountsRequest) {
      accountsError.value = error;
    }
  } finally {
    if (request === accountsRequest) {
      accountsLoading.value = false;
    }
  }
  return null;
}

async function submitOpenWallet(): Promise<void> {
  openCurrencyTouched.value = true;
  const currency = normalizedOpenCurrency.value;
  if (!currency || openPending.value) {
    return;
  }

  openPending.value = true;
  openError.value = null;
  successMessage.value = "";
  try {
    const result = await openWallet({ currency });
    await finishOpen(result.currency, "账户已可用。");
  } catch (error) {
    openError.value = error;
    if (requiresRecheck(error)) {
      const refreshed = await loadAccounts();
      const existing = refreshed?.find((account) => account.currency === currency);
      if (existing) {
        openError.value = null;
        await finishOpen(existing.currency, "已重新核对：账户已经存在，无需再次提交。");
      }
    }
  } finally {
    openPending.value = false;
  }
}

async function finishOpen(currency: string, message: string): Promise<void> {
  successMessage.value = `${currency} ${message}`;
  openForm.value = false;
  openCurrency.value = "";
  openCurrencyTouched.value = false;
  openError.value = null;
  if (!accounts.value.some((account) => account.currency === currency)) {
    await loadAccounts();
  }
}

function requiresRecheck(error: unknown): boolean {
  return !isApplicationError(error) || error.status === 0 || error.status >= 500;
}

function closeOpenForm(): void {
  if (!openPending.value) {
    openForm.value = false;
    openCurrency.value = "";
    openCurrencyTouched.value = false;
    openError.value = null;
  }
}
</script>
