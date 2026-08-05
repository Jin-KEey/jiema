<template>
  <div
    v-if="open"
    class="dialog-backdrop"
    role="presentation"
    @mousedown.self="$emit('cancel')"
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
          <p class="eyebrow">并发保护</p>
          <h2 :id="titleId">{{ title }}</h2>
        </div>
        <button
          class="icon-button"
          type="button"
          aria-label="关闭"
          data-dialog-close
          :disabled="pending"
          @click="$emit('cancel')"
        >
          ×
        </button>
      </header>

      <div v-if="conflict" class="alert alert--error" role="alert">
        <span class="alert__icon" aria-hidden="true">!</span>
        <div>
          <strong>数据已被其他操作修改</strong>
          <p>请先刷新最新数据，再确认是否重新提交。</p>
        </div>
      </div>

      <slot></slot>

      <footer class="dialog-card__actions">
        <button
          v-if="conflict"
          class="button button--secondary"
          type="button"
          :disabled="pending"
          @click="$emit('refresh')"
        >
          刷新数据
        </button>
        <button
          class="button button--secondary"
          type="button"
          :disabled="pending"
          @click="$emit('cancel')"
        >
          取消
        </button>
        <button
          class="button button--primary"
          type="button"
          :disabled="pending || conflict"
          @click="$emit('submit', version)"
        >
          {{ pending ? "保存中…" : "确认保存" }}
        </button>
      </footer>
    </section>
  </div>
</template>

<script setup lang="ts">
import { useId } from "vue";

withDefaults(
  defineProps<{
    open: boolean;
    title: string;
    version: string;
    pending?: boolean;
    conflict?: boolean;
  }>(),
  { pending: false, conflict: false },
);

defineEmits<{
  cancel: [];
  refresh: [];
  submit: [version: string];
}>();

const titleId = useId();
</script>
