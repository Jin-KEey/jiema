<template>
  <div class="public-shell">
    <div class="public-shell__ambient public-shell__ambient--one" />
    <div class="public-shell__ambient public-shell__ambient--two" />

    <section class="public-story" aria-labelledby="story-title">
      <AppBrand />
      <div class="public-story__content">
        <p class="eyebrow">稳定、安全、可追踪</p>
        <h1 id="story-title">把消息服务的每个环节，放在清晰的控制之中。</h1>
        <p>
          从商品与订单，到钱包、开发者接入和风控，使用同一套经过验证的业务事实。
        </p>
      </div>
      <ul class="trust-list" aria-label="安全特性">
        <li><span aria-hidden="true">01</span> 服务端会话</li>
        <li><span aria-hidden="true">02</span> 动态 CSRF 防护</li>
        <li><span aria-hidden="true">03</span> 全链路请求标识</li>
      </ul>
    </section>

    <main id="main-content" class="public-panel" tabindex="-1">
      <div class="public-panel__inner">
        <slot />
      </div>
      <p class="public-panel__foot">ApiStation · 网站会话与客户 OpenAPI 安全隔离</p>
    </main>
  </div>
</template>

<script setup lang="ts">
import AppBrand from "@/components/AppBrand.vue";
</script>
