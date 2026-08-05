<template>
  <PublicShell>
    <div class="auth-heading">
      <p class="eyebrow">建立你的工作区</p>
      <h2>创建账号</h2>
      <p>注册后使用同一账号访问用户中心。</p>
    </div>

    <ApiErrorAlert :error="submitError" />

    <form class="auth-form" novalidate @submit.prevent="submit">
      <div class="field">
        <label for="username">用户名</label>
        <input
          id="username"
          v-model.trim="form.username"
          name="username"
          type="text"
          autocomplete="username"
          maxlength="32"
          :aria-invalid="Boolean(errors.username)"
          :aria-describedby="errors.username ? 'username-error' : 'username-hint'"
          :disabled="auth.loading"
          required
        />
        <p id="username-hint" class="field__hint">4–32 位，以字母开头。</p>
        <p v-if="errors.username" id="username-error" class="field__error">
          {{ errors.username }}
        </p>
      </div>

      <div class="field">
        <label for="nickname">昵称 <span>可选</span></label>
        <input
          id="nickname"
          v-model.trim="form.nickname"
          name="nickname"
          type="text"
          autocomplete="nickname"
          maxlength="64"
          :aria-invalid="Boolean(errors.nickname)"
          :disabled="auth.loading"
        />
        <p v-if="errors.nickname" class="field__error">{{ errors.nickname }}</p>
      </div>

      <PasswordInput
        id="password"
        v-model="form.password"
        name="password"
        label="密码"
        autocomplete="new-password"
        :error="errors.password"
        :disabled="auth.loading"
      />

      <ul class="password-rules" aria-label="密码要求">
        <li :class="{ met: form.password.length >= 8 && form.password.length <= 72 }">8–72 位</li>
        <li :class="{ met: /[A-Z]/.test(form.password) && /[a-z]/.test(form.password) }">大小写字母</li>
        <li :class="{ met: /\d/.test(form.password) }">数字</li>
        <li :class="{ met: /[^A-Za-z0-9]/.test(form.password) }">特殊字符</li>
      </ul>

      <PasswordInput
        id="password-confirmation"
        v-model="form.confirmation"
        name="passwordConfirmation"
        label="确认密码"
        autocomplete="new-password"
        :error="errors.confirmation"
        :disabled="auth.loading"
      />

      <button class="button button--primary button--wide" type="submit" :disabled="auth.loading">
        <span v-if="auth.loading" class="spinner" aria-hidden="true" />
        {{ auth.loading ? "正在创建…" : "创建账号" }}
      </button>
    </form>

    <p class="auth-switch">
      已有账号？
      <RouterLink to="/login">返回登录</RouterLink>
    </p>
  </PublicShell>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { RouterLink, useRouter } from "vue-router";

import { isApplicationError } from "@/api/errors";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import PasswordInput from "@/components/PasswordInput.vue";
import PublicShell from "@/layouts/PublicShell.vue";
import { useAuthStore } from "@/stores/auth";
import { validatePassword, validateUsername } from "@/utils/validation";

const auth = useAuthStore();
const router = useRouter();
const submitError = ref<unknown>(null);
const form = reactive({
  username: "",
  nickname: "",
  password: "",
  confirmation: "",
});
const errors = reactive<Record<"username" | "nickname" | "password" | "confirmation", string | null>>({
  username: null,
  nickname: null,
  password: null,
  confirmation: null,
});

function clearSensitiveFields(): void {
  form.password = "";
  form.confirmation = "";
}

async function submit(): Promise<void> {
  submitError.value = null;
  errors.username = validateUsername(form.username).message;
  errors.nickname = form.nickname.length > 64 ? "昵称不能超过 64 个字符。" : null;
  errors.password = validatePassword(form.password).message;
  errors.confirmation = form.password !== form.confirmation ? "两次输入的密码不一致。" : null;
  if (Object.values(errors).some(Boolean)) {
    return;
  }

  const username = form.username;
  try {
    await auth.register({
      username,
      password: form.password,
      ...(form.nickname ? { nickname: form.nickname } : {}),
    });
    clearSensitiveFields();
    await router.replace({
      name: "login",
      query: { registered: "1", username },
    });
  } catch (error) {
    clearSensitiveFields();
    submitError.value = error;
    if (isApplicationError(error)) {
      errors.username = error.fieldMessage("username");
      errors.nickname = error.fieldMessage("nickname");
      errors.password = error.fieldMessage("password");
    }
  }
}
</script>
