<template>
  <a
    class="skip-link"
    href="#main-content"
    @click.prevent="focusMain"
  >
    跳到主要内容
  </a>
  <RouterView />
</template>

<script setup lang="ts">
import { RouterView } from "vue-router";

function focusMain(): void {
  const main = document.querySelector<HTMLElement>("#main-content");
  window.requestAnimationFrame(() => {
    main?.focus({ preventScroll: true });
    main?.scrollIntoView({ block: "start" });
  });
}
</script>
