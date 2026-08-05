<template>
  <div class="app-shell">
    <aside class="sidebar" :class="{ 'sidebar--open': menuOpen }">
      <div class="sidebar__head">
        <AppBrand />
        <button
          type="button"
          class="icon-button sidebar__close"
          aria-label="关闭导航"
          @click="menuOpen = false"
        >
          ×
        </button>
      </div>

      <nav class="main-nav" aria-label="主导航">
        <p class="main-nav__label">工作区</p>
        <RouterLink to="/dashboard" @click="menuOpen = false">
          <span class="nav-icon" aria-hidden="true">⌂</span>
          工作台
        </RouterLink>
        <RouterLink to="/products" @click="menuOpen = false">
          <span class="nav-icon" aria-hidden="true">◇</span>
          商品目录
        </RouterLink>
        <RouterLink to="/orders" @click="menuOpen = false">
          <span class="nav-icon" aria-hidden="true">▤</span>
          我的订单
        </RouterLink>
        <RouterLink to="/wallet" @click="menuOpen = false">
          <span class="nav-icon" aria-hidden="true">◎</span>
          钱包中心
        </RouterLink>
        <RouterLink to="/api-clients" @click="menuOpen = false">
          <span class="nav-icon" aria-hidden="true">⌘</span>
          开发者中心
        </RouterLink>

        <template v-if="auth.isAdmin">
          <p class="main-nav__label main-nav__label--spaced">管理</p>
          <RouterLink to="/admin" @click="menuOpen = false">
            <span class="nav-icon" aria-hidden="true">▦</span>
            管理后台
          </RouterLink>
        </template>
      </nav>

      <div class="sidebar__foot">
        <RouterLink class="sidebar__security" to="/settings/security" @click="menuOpen = false">
          <span class="nav-icon" aria-hidden="true">◈</span>
          安全设置
        </RouterLink>
        <div class="user-card">
          <span class="avatar" aria-hidden="true">{{ initial }}</span>
          <div>
            <strong>{{ auth.displayName }}</strong>
            <small>{{ auth.user?.username }}</small>
          </div>
          <button
            type="button"
            class="icon-button"
            aria-label="退出登录"
            :disabled="auth.loading"
            @click="handleLogout"
          >
            ↗
          </button>
        </div>
        <ApiErrorAlert :error="logoutError" />
      </div>
    </aside>

    <div
      v-if="menuOpen"
      class="sidebar-backdrop"
      aria-hidden="true"
      @click="menuOpen = false"
    />

    <div class="app-main">
      <header class="topbar">
        <button
          type="button"
          class="icon-button topbar__menu"
          aria-label="打开导航"
          @click="menuOpen = true"
        >
          ☰
        </button>
        <div>
          <p class="topbar__context">ApiStation Console</p>
          <strong>{{ title }}</strong>
        </div>
        <span class="session-badge"><i /> 会话已保护</span>
      </header>
      <main id="main-content" class="page-container" tabindex="-1">
        <slot />
      </main>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import { RouterLink, useRouter } from "vue-router";

import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import AppBrand from "@/components/AppBrand.vue";
import { useAuthStore } from "@/stores/auth";

defineProps<{
  title: string;
}>();

const auth = useAuthStore();
const router = useRouter();
const menuOpen = ref(false);
const logoutError = ref<unknown>(null);
const initial = computed(() => auth.displayName.slice(0, 1).toUpperCase());

async function handleLogout(): Promise<void> {
  logoutError.value = null;
  try {
    await auth.logout();
    await router.replace({ name: "login" });
  } catch (error) {
    logoutError.value = error;
  }
}
</script>
