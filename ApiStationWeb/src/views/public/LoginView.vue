<template>
  <PublicShell>
    <div class="auth-heading">
      <p class="eyebrow">欢迎回来</p>
      <h2>登录控制台</h2>
      <p>使用你的 ApiStation 账号继续。</p>
    </div>

    <div v-if="successMessage" class="alert alert--success" role="status">
      <span class="alert__icon" aria-hidden="true">✓</span>
      <strong>{{ successMessage }}</strong>
    </div>
    <ApiErrorAlert :error="submitError" />

    <form class="auth-form" novalidate @submit.prevent="submit">
      <div class="field">
        <label for="username">用户名</label>
        <input
          id="username"
          v-model.trim="username"
          name="username"
          type="text"
          autocomplete="username"
          maxlength="32"
          :aria-invalid="Boolean(usernameError)"
          :aria-describedby="usernameError ? 'username-error' : undefined"
          :disabled="auth.loading"
          autofocus
          required
        />
        <p v-if="usernameError" id="username-error" class="field__error">
          {{ usernameError }}
        </p>
      </div>

      <PasswordInput
        id="password"
        v-model="password"
        name="password"
        label="密码"
        autocomplete="current-password"
        :error="passwordError"
        :disabled="auth.loading"
      />

      <button class="button button--primary button--wide" type="submit" :disabled="auth.loading">
        <span v-if="auth.loading" class="spinner" aria-hidden="true" />
        {{ auth.loading ? "正在验证…" : "安全登录" }}
      </button>
    </form>

    <p class="auth-switch">
      还没有账号？
      <RouterLink to="/register">创建账号</RouterLink>
    </p>
  </PublicShell>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import { RouterLink, useRoute, useRouter } from "vue-router";

import { isApplicationError } from "@/api/errors";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import PasswordInput from "@/components/PasswordInput.vue";
import PublicShell from "@/layouts/PublicShell.vue";
import { useAuthStore } from "@/stores/auth";
import { validateUsername } from "@/utils/validation";

const auth = useAuthStore();
const route = useRoute();
const router = useRouter();
const username = ref(typeof route.query.username === "string" ? route.query.username : "");
const password = ref("");
const usernameError = ref<string | null>(null);
const passwordError = ref<string | null>(null);
const submitError = ref<unknown>(null);

const successMessage = computed(() => {
  if (route.query.registered === "1") {
    return "账号创建成功，请登录。";
  }
  if (route.query.passwordChanged === "1") {
    return "密码已更新，请使用新密码登录。";
  }
  return null;
});

function destination(): string {
  const redirect = route.query.redirect;
  if (
    typeof redirect === "string" &&
    redirect.startsWith("/") &&
    !redirect.startsWith("//")
  ) {
    return redirect;
  }
  return "/dashboard";
}

async function submit(): Promise<void> {
  submitError.value = null;
  usernameError.value = validateUsername(username.value).message;
  passwordError.value = !password.value
    ? "请输入密码。"
    : password.value.length > 72
      ? "密码不能超过 72 位。"
      : null;
  if (usernameError.value || passwordError.value) {
    return;
  }

  try {
    await auth.login({ username: username.value, password: password.value });
    password.value = "";
    await router.replace(destination());
  } catch (error) {
    password.value = "";
    submitError.value = error;
    if (isApplicationError(error)) {
      usernameError.value = error.fieldMessage("username");
      passwordError.value = error.fieldMessage("password");
    }
  }
}
</script>
