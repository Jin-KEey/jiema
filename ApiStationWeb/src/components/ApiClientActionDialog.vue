<template>
  <div v-if="open" class="dialog-backdrop" role="presentation">
    <section v-modal-focus class="dialog-card" role="dialog" aria-modal="true" :aria-labelledby="titleId">
      <header class="dialog-card__heading">
        <div>
          <p class="eyebrow" :class="mode === 'disable' ? 'eyebrow--danger' : 'eyebrow--warning'">高风险操作</p>
          <h2 :id="titleId">{{ title }}</h2>
        </div>
        <button class="icon-button" type="button" aria-label="关闭" data-dialog-close :disabled="pending" @click="emit('cancel')">×</button>
      </header>

      <p class="dialog-card__description">{{ description }}</p>
      <ApiErrorAlert :error="error" />
      <form class="api-client-form" @submit.prevent="submit">
        <div v-if="mode === 'reset'" class="field">
          <label for="api-client-reset-expires">新的过期时间 <span>可选，留空保持不变</span></label>
          <input id="api-client-reset-expires" v-model="expiresAt" type="datetime-local" :disabled="pending" />
          <p v-if="fieldError === 'expires'" class="field__error">过期时间必须晚于当前时间；已过期 Client 必须设置新时间。</p>
        </div>
        <div v-if="mode === 'whitelist'" class="field">
          <label for="api-client-whitelist">IP / CIDR 白名单 <span>每行一项，空列表表示不限制</span></label>
          <textarea id="api-client-whitelist" v-model="whitelistText" rows="7" spellcheck="false" :disabled="pending"></textarea>
          <p class="field__hint">最多 64 行；服务端会校验并返回规范化、去重和排序后的值。</p>
          <p v-if="fieldError === 'whitelist'" class="field__error">白名单最多 64 项，每项最多 64 个字符且不能只含空白。</p>
        </div>
        <div class="field">
          <label for="api-client-action-reason">操作原因</label>
          <textarea id="api-client-action-reason" v-model="reason" rows="3" maxlength="255" :disabled="pending"></textarea>
          <p v-if="fieldError === 'reason'" class="field__error">请输入 1–255 个字符的原因。</p>
        </div>
        <PasswordInput
          id="api-client-action-password"
          v-model="currentPassword"
          name="currentPassword"
          label="当前密码"
          autocomplete="current-password"
          :error="fieldError === 'password' ? '请输入当前密码。' : null"
          :disabled="pending"
        />
        <footer class="dialog-card__actions">
          <button class="button button--secondary" type="button" :disabled="pending" @click="emit('cancel')">取消</button>
          <button class="button" :class="mode === 'disable' ? 'button--danger' : 'button--primary'" type="submit" :disabled="pending">
            {{ pending ? "提交中…" : confirmLabel }}
          </button>
        </footer>
      </form>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, useId, watch } from "vue";

import type {
  ApiClientActionMode,
  ApiClientActionSubmission,
  ApiClientItem,
} from "@/api/api-client";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import PasswordInput from "@/components/PasswordInput.vue";

const props = withDefaults(defineProps<{
  open: boolean;
  mode: ApiClientActionMode;
  client: ApiClientItem;
  pending?: boolean;
  error: unknown;
}>(), { pending: false });
const emit = defineEmits<{ cancel: []; submit: [request: ApiClientActionSubmission] }>();
const titleId = useId();
const reason = ref("");
const currentPassword = ref("");
const expiresAt = ref("");
const whitelistText = ref("");
const fieldError = ref<"reason" | "password" | "expires" | "whitelist" | null>(null);

const title = computed(() => ({ reset: "轮换 Client Secret", disable: "禁用 API Client", whitelist: "更新 IP 白名单" })[props.mode]);
const description = computed(() => ({
  reset: "旧 Secret 将立即失效，新 Secret 仅展示一次。结果未知时不会自动重放。",
  disable: "禁用后此 Client 不能再访问开放 API，该操作不会自动重放。",
  whitelist: "空列表代表允许任意来源；更新结果以后端回读的规范值为准。",
})[props.mode]);
const confirmLabel = computed(() => ({ reset: "确认轮换", disable: "确认禁用", whitelist: "保存白名单" })[props.mode]);

watch(() => [props.open, props.mode, props.client.version] as const, ([open]) => {
  if (open) {
    reason.value = "";
    currentPassword.value = "";
    expiresAt.value = "";
    whitelistText.value = props.client.ipWhitelist.join("\n");
    fieldError.value = null;
  } else {
    currentPassword.value = "";
  }
});

function submit(): void {
  const password = currentPassword.value;
  currentPassword.value = "";
  const normalizedReason = reason.value.trim();
  if (!normalizedReason || normalizedReason.length > 255) {
    fieldError.value = "reason";
    return;
  }
  if (!password || password.length > 72) {
    fieldError.value = "password";
    return;
  }
  if (props.mode === "reset" && ((expiresAt.value && new Date(expiresAt.value).getTime() <= Date.now()) || (props.client.status === "EXPIRED" && !expiresAt.value))) {
    fieldError.value = "expires";
    return;
  }
  const entries = props.mode === "whitelist"
    ? whitelistText.value.split(/\r?\n/).filter((entry) => entry.trim().length > 0).map((entry) => entry.trim())
    : [];
  if (entries.length > 64 || entries.some((entry) => entry.length > 64)) {
    fieldError.value = "whitelist";
    return;
  }
  fieldError.value = null;
  emit("submit", {
    version: props.client.version,
    reason: normalizedReason,
    currentPassword: password,
    ...(props.mode === "reset" && expiresAt.value ? { expiresAt: expiresAt.value } : {}),
    ...(props.mode === "whitelist" ? { ipWhitelist: entries } : {}),
  });
}
</script>
