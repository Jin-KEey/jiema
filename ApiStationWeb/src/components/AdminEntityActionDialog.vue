<template>
  <div v-if="open" class="dialog-backdrop" role="presentation">
    <section v-modal-focus class="dialog-card" role="dialog" aria-modal="true" :aria-labelledby="titleId">
      <header class="dialog-card__heading">
        <div><p class="eyebrow" :class="kind === 'delete' ? 'eyebrow--danger' : 'eyebrow--warning'">ADMIN 写操作</p><h2 :id="titleId">{{ title }}</h2></div>
        <button class="icon-button" type="button" aria-label="关闭" data-dialog-close :disabled="pending" @click="emit('cancel')">×</button>
      </header>
      <p class="dialog-card__description">{{ description }}</p>
      <ApiErrorAlert :error="error" />
      <form class="api-client-form" @submit.prevent="submit">
        <div v-if="kind === 'status'" class="field">
          <label for="admin-target-status">目标状态</label>
          <select id="admin-target-status" v-model="targetStatus" :disabled="pending">
            <option value="">请选择</option>
            <option v-for="status in statuses" :key="status" :value="status">{{ statusLabel(status) }}</option>
          </select>
          <p v-if="fieldError === 'status'" class="field__error">请选择不同于当前状态的目标状态。</p>
        </div>
        <div class="field">
          <label for="admin-action-reason">操作原因</label>
          <textarea id="admin-action-reason" v-model="reason" rows="4" maxlength="255" :disabled="pending"></textarea>
          <p v-if="fieldError === 'reason'" class="field__error">请输入 1–255 个字符的原因。</p>
        </div>
        <footer class="dialog-card__actions">
          <button class="button button--secondary" type="button" :disabled="pending" @click="emit('cancel')">取消</button>
          <button class="button" :class="kind === 'delete' ? 'button--danger' : 'button--primary'" type="submit" :disabled="pending">{{ pending ? "提交中…" : confirmLabel }}</button>
        </footer>
      </form>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, useId, watch } from "vue";

import ApiErrorAlert from "@/components/ApiErrorAlert.vue";

const props = withDefaults(defineProps<{
  open: boolean;
  kind: "status" | "delete";
  entityName: string;
  currentStatus: string;
  statuses: readonly string[];
  pending?: boolean;
  error: unknown;
}>(), { pending: false });
const emit = defineEmits<{ cancel: []; confirm: [value: { status?: string; reason: string }] }>();
const titleId = useId();
const targetStatus = ref("");
const reason = ref("");
const fieldError = ref<"status" | "reason" | null>(null);
const title = computed(() => props.kind === "delete" ? `删除 ${props.entityName}` : `修改 ${props.entityName} 状态`);
const description = computed(() => props.kind === "delete"
  ? "删除受历史引用保护；请求结果未知时不会自动再次删除。"
  : "该状态会影响业务可用性；冲突或结果未知时只读取最新数据。" );
const confirmLabel = computed(() => props.kind === "delete" ? "确认删除" : "确认修改状态");

watch(() => [props.open, props.kind, props.currentStatus] as const, ([open]) => {
  if (open) {
    targetStatus.value = "";
    reason.value = "";
    fieldError.value = null;
  }
});

function statusLabel(status: string): string {
  return ({ ACTIVE: "启用", INACTIVE: "停用", DRAFT: "草稿", FROZEN: "冻结" } as Record<string, string>)[status] ?? status;
}

function submit(): void {
  const normalized = reason.value.trim();
  if (props.kind === "status" && (!targetStatus.value || targetStatus.value === props.currentStatus)) {
    fieldError.value = "status";
    return;
  }
  if (!normalized || normalized.length > 255) {
    fieldError.value = "reason";
    return;
  }
  fieldError.value = null;
  emit("confirm", { ...(props.kind === "status" ? { status: targetStatus.value } : {}), reason: normalized });
}
</script>
