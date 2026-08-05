<template>
  <div v-if="open" class="dialog-backdrop" role="presentation">
    <section v-modal-focus class="dialog-card" role="dialog" aria-modal="true" :aria-labelledby="titleId">
      <header class="dialog-card__heading">
        <div>
          <p class="eyebrow">凭据创建</p>
          <h2 :id="titleId">创建 API Client</h2>
        </div>
        <button class="icon-button" type="button" aria-label="关闭" data-dialog-close :disabled="pending" @click="emit('cancel')">×</button>
      </header>

      <div class="security-note">
        <span aria-hidden="true">◇</span>
        <div>
          <strong>Secret 只会返回一次</strong>
          <p>创建需要当前密码再认证；请求结果未知时页面只重新查询列表，不会自动再次创建。</p>
        </div>
      </div>
      <ApiErrorAlert :error="error" />

      <form class="api-client-form" @submit.prevent="submit">
        <div class="field">
          <label for="api-client-name">客户端名称</label>
          <input id="api-client-name" v-model="clientName" maxlength="128" autocomplete="off" :disabled="pending" />
          <p v-if="fieldError === 'name'" class="field__error">请输入 1–128 个字符的客户端名称。</p>
        </div>
        <div class="field">
          <label for="api-client-rate">每分钟请求上限</label>
          <input id="api-client-rate" v-model="rateLimit" inputmode="numeric" autocomplete="off" :disabled="pending" />
          <p v-if="fieldError === 'rate'" class="field__error">请输入 1–10000 的整数。</p>
        </div>
        <div class="field">
          <label for="api-client-expires">过期时间 <span>可选</span></label>
          <input id="api-client-expires" v-model="expiresAt" type="datetime-local" :disabled="pending" />
          <p v-if="fieldError === 'expires'" class="field__error">过期时间必须晚于当前时间。</p>
        </div>
        <PasswordInput
          id="api-client-current-password"
          v-model="currentPassword"
          name="currentPassword"
          label="当前密码"
          autocomplete="current-password"
          :error="fieldError === 'password' ? '请输入当前密码。' : null"
          :disabled="pending"
        />
        <footer class="dialog-card__actions">
          <button class="button button--secondary" type="button" :disabled="pending" @click="emit('cancel')">取消</button>
          <button class="button button--primary" type="submit" :disabled="pending">{{ pending ? "创建中…" : "创建并查看 Secret" }}</button>
        </footer>
      </form>
    </section>
  </div>
</template>

<script setup lang="ts">
import { ref, useId, watch } from "vue";

import type { ApiClientCreateRequest } from "@/api/api-client";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import PasswordInput from "@/components/PasswordInput.vue";

const props = withDefaults(defineProps<{ open: boolean; pending?: boolean; error: unknown }>(), {
  pending: false,
});
const emit = defineEmits<{ cancel: []; submit: [request: ApiClientCreateRequest] }>();
const titleId = useId();
const clientName = ref("");
const rateLimit = ref("60");
const expiresAt = ref("");
const currentPassword = ref("");
const fieldError = ref<"name" | "rate" | "expires" | "password" | null>(null);

watch(() => props.open, (open) => {
  if (open) {
    clientName.value = "";
    rateLimit.value = "60";
    expiresAt.value = "";
    currentPassword.value = "";
    fieldError.value = null;
  } else {
    currentPassword.value = "";
  }
});

function submit(): void {
  const password = currentPassword.value;
  currentPassword.value = "";
  const name = clientName.value.trim();
  if (!name || name.length > 128) {
    fieldError.value = "name";
    return;
  }
  if (!/^\d+$/.test(rateLimit.value)) {
    fieldError.value = "rate";
    return;
  }
  const rate = Number(rateLimit.value);
  if (!Number.isInteger(rate) || rate < 1 || rate > 10_000) {
    fieldError.value = "rate";
    return;
  }
  if (expiresAt.value && new Date(expiresAt.value).getTime() <= Date.now()) {
    fieldError.value = "expires";
    return;
  }
  if (!password || password.length > 72) {
    fieldError.value = "password";
    return;
  }
  fieldError.value = null;
  const request: ApiClientCreateRequest = {
    clientName: name,
    rateLimitPerMinute: rate,
    currentPassword: password,
    ...(expiresAt.value ? { expiresAt: expiresAt.value } : {}),
  };
  emit("submit", request);
}
</script>
