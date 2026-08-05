<template>
  <RouterLink class="brand" to="/dashboard" aria-label="ApiStation 工作台">
    <span class="brand__mark" aria-hidden="true">
      <svg viewBox="0 0 40 40" role="img">
        <path d="M10 7.5h20a4 4 0 0 1 4 4v12a4 4 0 0 1-4 4H20l-7.5 6v-6H10a4 4 0 0 1-4-4v-12a4 4 0 0 1 4-4Z" />
        <path class="brand__signal" d="M13 20.5c4.8-6.1 9.5-6.1 14.2 0M16 23c2.8-3.4 5.5-3.4 8.2 0" />
      </svg>
    </span>
    <span>
      <strong>ApiStation</strong>
      <small>消息服务控制台</small>
    </span>
  </RouterLink>
</template>

<script setup lang="ts">
import { RouterLink } from "vue-router";
</script>
