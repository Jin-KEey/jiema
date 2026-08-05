<template>
  <div
    v-if="open && product"
    class="dialog-backdrop"
    role="presentation"
    @mousedown.self="cancel"
  >
    <section
      v-modal-focus
      class="dialog-card"
      role="dialog"
      aria-modal="true"
      :aria-labelledby="titleId"
    >
      <header class="dialog-card__heading">
        <div>
          <p class="eyebrow">确认下单</p>
          <h2 :id="titleId">{{ product.serviceName }} · {{ product.countryName }}</h2>
        </div>
        <button
          class="icon-button"
          type="button"
          aria-label="关闭"
          data-dialog-close
          :disabled="pending"
          @click="cancel"
        >
          ×
        </button>
      </header>

      <dl class="order-confirmation">
        <div><dt>商品编码</dt><dd>{{ product.skuCode }}</dd></div>
        <div><dt>运营商</dt><dd>{{ product.operatorCode || "自动匹配" }}</dd></div>
        <div>
          <dt>价格</dt>
          <dd><MoneyText :amount="product.salePrice" :currency="product.currency" /></dd>
        </div>
        <div><dt>有效时间</dt><dd>{{ product.validitySeconds }} 秒</dd></div>
      </dl>

      <div v-if="uncertain" class="alert alert--warning" role="alert">
        <span class="alert__icon" aria-hidden="true">!</span>
        <div>
          <strong>上次请求结果尚未确认</strong>
          <p>再次提交会复用同一个幂等键，不会创建一个新的用户动作。</p>
        </div>
      </div>
      <ApiErrorAlert :error="error" />

      <p class="dialog-card__description">
        下单会按后端规则校验余额、限购并冻结资金。请勿在多个窗口重复操作。
      </p>
      <footer class="dialog-card__actions">
        <button
          class="button button--secondary"
          type="button"
          :disabled="pending"
          @click="cancel"
        >
          取消
        </button>
        <button
          class="button button--primary"
          type="button"
          :disabled="pending || !idempotencyKey"
          @click="submit"
        >
          {{ pending ? "提交中…" : uncertain ? "确认重试同一请求" : "确认并创建订单" }}
        </button>
      </footer>
    </section>
  </div>
</template>

<script setup lang="ts">
import { ref, useId, watch } from "vue";

import type { ProductItem } from "@/api/catalog";
import type { OrderCreateRequest } from "@/api/order";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import MoneyText from "@/components/MoneyText.vue";

const props = withDefaults(
  defineProps<{
    open: boolean;
    product: ProductItem | null;
    pending?: boolean;
    uncertain?: boolean;
    error?: unknown;
  }>(),
  { pending: false, uncertain: false, error: undefined },
);

const emit = defineEmits<{
  cancel: [];
  submit: [request: OrderCreateRequest];
}>();

const titleId = useId();
const idempotencyKey = ref("");
let activeProductId: string | null = null;

watch(
  [() => props.open, () => props.product?.id],
  ([open, productId]) => {
    if (!open || !productId) {
      idempotencyKey.value = "";
      activeProductId = null;
      return;
    }
    if (!idempotencyKey.value || activeProductId !== productId) {
      idempotencyKey.value = `web-order-${crypto.randomUUID()}`;
      activeProductId = productId;
    }
  },
  { immediate: true },
);

function cancel(): void {
  if (!props.pending) {
    idempotencyKey.value = "";
    activeProductId = null;
    emit("cancel");
  }
}

function submit(): void {
  if (props.product && idempotencyKey.value && !props.pending) {
    emit("submit", {
      skuId: props.product.id,
      idempotencyKey: idempotencyKey.value,
    });
  }
}
</script>
