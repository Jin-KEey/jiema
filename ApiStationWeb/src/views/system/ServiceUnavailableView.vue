<template>
  <main id="main-content" class="standalone-state" tabindex="-1">
    <AppBrand />
    <section class="system-state panel">
      <span class="system-state__code">503</span>
      <p class="eyebrow">连接暂不可用</p>
      <h1>暂时无法连接 ApiStation</h1>
      <p>没有执行自动写入重试。请确认后端服务与本地代理状态，然后重新尝试。</p>
      <small v-if="reason" class="system-state__reason">错误代码：{{ reason }}</small>
      <button class="button button--primary" type="button" @click="retry">重新连接</button>
    </section>
  </main>
</template>

<script setup lang="ts">
import { useRoute, useRouter } from "vue-router";

import AppBrand from "@/components/AppBrand.vue";
import { useAuthStore } from "@/stores/auth";

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();
const reason = typeof route.query.reason === "string" ? route.query.reason : null;

async function retry(): Promise<void> {
  try {
    await auth.bootstrap(true);
    const from = typeof route.query.from === "string"
      && route.query.from.startsWith("/")
      && !route.query.from.startsWith("//")
      ? route.query.from
      : "/dashboard";
    await router.replace(from);
  } catch {
    // 保持当前安全错误页；不显示原始网络异常。
  }
}
</script>
