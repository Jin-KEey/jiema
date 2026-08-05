<template>
  <div
    v-if="open"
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
          <p class="eyebrow eyebrow--danger">高风险操作</p>
          <h2 :id="titleId">{{ title }}</h2>
        </div>
      </header>
      <p class="dialog-card__description">{{ description }}</p>
      <div class="field">
        <label :for="reasonId">操作原因</label>
        <textarea
          :id="reasonId"
          v-model="reason"
          maxlength="255"
          rows="4"
          :disabled="pending"
          placeholder="请填写可审计的操作原因"
        ></textarea>
        <p class="field__hint">必填，最多 255 个字符。</p>
      </div>
      <footer class="dialog-card__actions">
        <button
          class="button button--secondary"
          data-dialog-close
          type="button"
          :disabled="pending"
          @click="cancel"
        >
          取消
        </button>
        <button
          class="button button--danger"
          type="button"
          :disabled="pending || !reason.trim()"
          @click="confirm"
        >
          {{ pending ? "处理中…" : confirmLabel }}
        </button>
      </footer>
    </section>
  </div>
</template>

<script setup lang="ts">
import { ref, useId, watch } from "vue";

const props = withDefaults(
  defineProps<{
    open: boolean;
    title: string;
    description: string;
    confirmLabel?: string;
    pending?: boolean;
  }>(),
  { confirmLabel: "确认操作", pending: false },
);

const emit = defineEmits<{
  cancel: [];
  confirm: [reason: string];
}>();

const titleId = useId();
const reasonId = useId();
const reason = ref("");

watch(
  () => props.open,
  (open) => {
    if (!open) {
      reason.value = "";
    }
  },
);

function cancel(): void {
  if (!props.pending) {
    reason.value = "";
    emit("cancel");
  }
}

function confirm(): void {
  const normalized = reason.value.trim();
  if (normalized && !props.pending) {
    emit("confirm", normalized);
  }
}
</script>
