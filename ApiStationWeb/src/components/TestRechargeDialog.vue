<template>
  <div
    v-if="open"
    class="dialog-backdrop"
    role="presentation"
    @mousedown.self="cancel"
  >
    <section v-modal-focus class="dialog-card" role="dialog" aria-modal="true" :aria-labelledby="titleId">
      <header class="dialog-card__heading">
        <div>
          <p class="eyebrow eyebrow--warning">仅限测试环境能力</p>
          <h2 :id="titleId">创建 TEST 充值</h2>
        </div>
        <button class="icon-button" type="button" aria-label="关闭" data-dialog-close :disabled="pending" @click="cancel">×</button>
      </header>

      <div class="alert alert--warning" role="note">
        <span class="alert__icon" aria-hidden="true">!</span>
        <div><strong>这不是真实支付</strong><p>提交后由后端 TEST 渠道生成模拟充值事实，不会连接支付机构。</p></div>
      </div>

      <div v-if="uncertain" class="alert alert--warning" role="alert">
        <span class="alert__icon" aria-hidden="true">!</span>
        <div><strong>上次充值结果尚未确认</strong><p>再次提交会复用同一个幂等键；页面不会自动重放资金请求。</p></div>
      </div>
      <ApiErrorAlert :error="error" />

      <form class="recharge-form" @submit.prevent="submit">
        <div class="field">
          <label for="recharge-currency">入账账户</label>
          <select id="recharge-currency" v-model="currency" :disabled="pending || !activeAccounts.length">
            <option v-if="!activeAccounts.length" value="">没有可充值的活动账户</option>
            <option v-for="account in activeAccounts" :key="account.id" :value="account.currency">
              {{ account.currency }} · 可用余额 {{ formatMoney(account.availableBalance, account.currency) }}
            </option>
          </select>
          <p v-if="fieldMessage('currency')" class="field__error">{{ fieldMessage("currency") }}</p>
        </div>

        <div class="field">
          <label for="recharge-amount">测试充值金额</label>
          <input
            id="recharge-amount"
            v-model="amount"
            inputmode="decimal"
            autocomplete="off"
            placeholder="例如 10.0000"
            :disabled="pending"
            :aria-invalid="amountTouched && !amountValidation.valid"
            @blur="amountTouched = true"
          />
          <p v-if="amountTouched && !amountValidation.valid" class="field__error">{{ amountValidation.message }}</p>
          <p v-else-if="fieldMessage('amount')" class="field__error">{{ fieldMessage("amount") }}</p>
          <p v-else class="field__hint">最小 0.0001，整数部分最多 15 位，最多 4 位小数。</p>
        </div>

        <footer class="dialog-card__actions">
          <button class="button button--secondary" type="button" :disabled="pending" @click="cancel">取消</button>
          <button class="button button--primary" type="submit" :disabled="pending || !activeAccounts.length || !idempotencyKey">
            {{ pending ? "提交中…" : uncertain ? "确认重试同一充值" : "创建 TEST 充值" }}
          </button>
        </footer>
      </form>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, useId, watch } from "vue";

import { isApplicationError } from "@/api/errors";
import type {
  WalletAccountItem,
  WalletRechargeCreateRequest,
} from "@/api/wallet";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import { formatMoney } from "@/utils/format";
import { normalizeCurrency, validateRechargeAmount } from "@/utils/validation";

const props = withDefaults(
  defineProps<{
    open: boolean;
    accounts: readonly WalletAccountItem[];
    defaultCurrency?: string;
    pending?: boolean;
    uncertain?: boolean;
    error?: unknown;
  }>(),
  {
    defaultCurrency: "",
    pending: false,
    uncertain: false,
    error: undefined,
  },
);

const emit = defineEmits<{
  cancel: [];
  submit: [request: WalletRechargeCreateRequest];
}>();

const titleId = useId();
const currency = ref("");
const amount = ref("");
const amountTouched = ref(false);
const idempotencyKey = ref("");
const activeAccounts = computed(() =>
  props.accounts.filter((account) => account.status === "ACTIVE"),
);
const amountValidation = computed(() => validateRechargeAmount(amount.value));

watch(
  [
    () => props.open,
    () => props.defaultCurrency,
    () => activeAccounts.value.map((account) => account.currency).join(","),
  ],
  ([open]) => {
    if (!open) {
      reset();
      return;
    }
    if (!idempotencyKey.value) {
      idempotencyKey.value = `web-recharge-${crypto.randomUUID()}`;
    }
    const preferred = normalizeCurrency(props.defaultCurrency);
    const available = activeAccounts.value.map((account) => account.currency);
    if (!available.includes(currency.value)) {
      currency.value = preferred && available.includes(preferred)
        ? preferred
        : (available[0] ?? "");
    }
  },
  { immediate: true },
);

function fieldMessage(field: string): string | null {
  return isApplicationError(props.error) ? props.error.fieldMessage(field) : null;
}

function cancel(): void {
  if (!props.pending) {
    reset();
    emit("cancel");
  }
}

function submit(): void {
  amountTouched.value = true;
  const normalizedCurrency = normalizeCurrency(currency.value);
  if (
    !props.pending &&
    normalizedCurrency &&
    amountValidation.value.valid &&
    idempotencyKey.value
  ) {
    emit("submit", {
      currency: normalizedCurrency,
      amount: amount.value.trim(),
      idempotencyKey: idempotencyKey.value,
    });
  }
}

function reset(): void {
  currency.value = "";
  amount.value = "";
  amountTouched.value = false;
  idempotencyKey.value = "";
}
</script>
