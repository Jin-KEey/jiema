<template>
  <main id="main-content" class="standalone-state" tabindex="-1">
    <AppBrand />
    <section class="system-state panel">
      <span class="system-state__code">404</span>
      <p class="eyebrow">页面不存在</p>
      <h1>这里没有你要找的内容</h1>
      <p>地址可能已变化，或该功能尚未开放。</p>
      <RouterLink class="button button--primary" to="/dashboard">返回工作台</RouterLink>
    </section>
  </main>
</template>

<script setup lang="ts">
import { RouterLink } from "vue-router";

import AppBrand from "@/components/AppBrand.vue";
</script>
