<template>
  <AppShell title="无权访问">
    <section class="system-state panel">
      <span class="system-state__code">403</span>
      <p class="eyebrow">权限边界已生效</p>
      <h1>你没有访问此页面的权限</h1>
      <p>管理员页面需要后端会话包含 ADMIN 角色。前端菜单不会改变后端的权限判断。</p>
      <RouterLink class="button button--primary" to="/dashboard">返回工作台</RouterLink>
    </section>
  </AppShell>
</template>

<script setup lang="ts">
import { RouterLink } from "vue-router";

import AppShell from "@/layouts/AppShell.vue";
</script>
