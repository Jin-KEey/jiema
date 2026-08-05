<template>
  <AppShell title="工作台">
    <section class="welcome-card">
      <div>
        <p class="eyebrow">会话已连接</p>
        <h1>{{ greeting }}，{{ auth.displayName }}</h1>
        <p>商品、订单、钱包资金事实和 API Client 凭据生命周期已经可用；管理能力将按阶段继续接入。</p>
      </div>
      <div class="welcome-card__signal" aria-hidden="true">
        <span />
        <span />
        <span />
      </div>
    </section>

    <section class="status-grid" aria-label="当前安全状态">
      <article class="status-card">
        <span class="status-card__icon status-card__icon--teal" aria-hidden="true">S</span>
        <div>
          <p>网站会话</p>
          <strong>已通过服务端保护</strong>
          <small>浏览器不读取 JSESSIONID</small>
        </div>
      </article>
      <article class="status-card">
        <span class="status-card__icon status-card__icon--blue" aria-hidden="true">C</span>
        <div>
          <p>修改请求</p>
          <strong>动态 CSRF 已就绪</strong>
          <small>请求头名称由后端下发</small>
        </div>
      </article>
      <article class="status-card">
        <span class="status-card__icon status-card__icon--amber" aria-hidden="true">R</span>
        <div>
          <p>问题追踪</p>
          <strong>请求标识已启用</strong>
          <small>错误时可提供 Request ID</small>
        </div>
      </article>
    </section>

    <section class="content-grid">
      <article class="panel roadmap-panel">
        <div class="panel__heading">
          <div>
            <p class="eyebrow">能力路线</p>
            <h2>接下来可以做什么</h2>
          </div>
          <span class="pill">持续交付</span>
        </div>
        <ol class="roadmap-list">
          <li>
            <span>01</span>
            <div><strong>认证与安全基础</strong><small>登录、注册、CSRF、角色路由</small></div>
            <em>已完成</em>
          </li>
          <li>
            <span>02</span>
            <div><strong>商品与订单</strong><small>筛选、幂等下单、状态轮询</small></div>
            <em>已完成</em>
          </li>
          <li>
            <span>03</span>
            <div><strong>钱包中心</strong><small>账户、TEST 充值、只读资金流水</small></div>
            <em>已完成</em>
          </li>
          <li class="is-current">
            <span>04</span>
            <div><strong>开发者中心</strong><small>API Client 创建、轮换、禁用与白名单</small></div>
            <em>当前</em>
          </li>
          <li>
            <span>05</span>
            <div><strong>管理后台</strong><small>用户、商品、风控与审计</small></div>
          </li>
        </ol>
      </article>

      <article class="panel account-panel">
        <div class="panel__heading">
          <div>
            <p class="eyebrow">当前账号</p>
            <h2>身份信息</h2>
          </div>
        </div>
        <dl class="detail-list">
          <div><dt>用户名</dt><dd>{{ auth.user?.username }}</dd></div>
          <div><dt>昵称</dt><dd>{{ auth.user?.nickname || "未设置" }}</dd></div>
          <div><dt>角色</dt><dd>{{ auth.user?.roles.join(" / ") || "USER" }}</dd></div>
        </dl>
        <RouterLink class="button button--primary button--wide" to="/api-clients">
          管理 API Client
        </RouterLink>
      </article>
    </section>
  </AppShell>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { RouterLink } from "vue-router";

import AppShell from "@/layouts/AppShell.vue";
import { useAuthStore } from "@/stores/auth";

const auth = useAuthStore();
const greeting = computed(() => {
  const hour = new Date().getHours();
  if (hour < 6) return "夜深了";
  if (hour < 12) return "早上好";
  if (hour < 18) return "下午好";
  return "晚上好";
});
</script>
