<template>
  <AppShell title="安全设置">
    <div class="page-heading">
      <div>
        <p class="eyebrow">账号保护</p>
        <h1>更新登录密码</h1>
        <p>修改成功后，当前会话会立即退出，需要使用新密码重新登录。</p>
      </div>
    </div>

    <section class="panel form-panel">
      <div class="security-note">
        <span aria-hidden="true">◈</span>
        <div>
          <strong>敏感信息只用于本次请求</strong>
          <p>当前密码和新密码不会保存到浏览器存储、URL 或前端日志。</p>
        </div>
      </div>

      <ApiErrorAlert :error="submitError" />

      <form class="settings-form" novalidate @submit.prevent="submit">
        <PasswordInput
          id="current-password"
          v-model="form.currentPassword"
          name="currentPassword"
          label="当前密码"
          autocomplete="current-password"
          :error="errors.currentPassword"
          :disabled="auth.loading"
        />
        <PasswordInput
          id="new-password"
          v-model="form.newPassword"
          name="newPassword"
          label="新密码"
          autocomplete="new-password"
          :error="errors.newPassword"
          :disabled="auth.loading"
        />
        <PasswordInput
          id="confirm-new-password"
          v-model="form.confirmation"
          name="confirmation"
          label="确认新密码"
          autocomplete="new-password"
          :error="errors.confirmation"
          :disabled="auth.loading"
        />
        <div class="form-actions">
          <RouterLink class="button button--ghost" to="/dashboard">取消</RouterLink>
          <button class="button button--primary" type="submit" :disabled="auth.loading">
            <span v-if="auth.loading" class="spinner" aria-hidden="true" />
            {{ auth.loading ? "正在更新…" : "更新并重新登录" }}
          </button>
        </div>
      </form>
    </section>
  </AppShell>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { RouterLink, useRouter } from "vue-router";

import { isApplicationError } from "@/api/errors";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import PasswordInput from "@/components/PasswordInput.vue";
import AppShell from "@/layouts/AppShell.vue";
import { useAuthStore } from "@/stores/auth";
import { validatePassword } from "@/utils/validation";

const auth = useAuthStore();
const router = useRouter();
const submitError = ref<unknown>(null);
const form = reactive({ currentPassword: "", newPassword: "", confirmation: "" });
const errors = reactive({
  currentPassword: null as string | null,
  newPassword: null as string | null,
  confirmation: null as string | null,
});

function clearSensitiveFields(): void {
  form.currentPassword = "";
  form.newPassword = "";
  form.confirmation = "";
}

async function submit(): Promise<void> {
  submitError.value = null;
  errors.currentPassword = form.currentPassword ? null : "请输入当前密码。";
  errors.newPassword = validatePassword(form.newPassword).message;
  errors.confirmation = form.newPassword === form.confirmation ? null : "两次输入的新密码不一致。";
  if (Object.values(errors).some(Boolean)) {
    return;
  }

  try {
    await auth.changePassword({
      currentPassword: form.currentPassword,
      newPassword: form.newPassword,
    });
    clearSensitiveFields();
    await router.replace({ name: "login", query: { passwordChanged: "1" } });
  } catch (error) {
    clearSensitiveFields();
    submitError.value = error;
    if (isApplicationError(error)) {
      errors.currentPassword = error.fieldMessage("currentPassword");
      errors.newPassword = error.fieldMessage("newPassword");
    }
  }
}
</script>
