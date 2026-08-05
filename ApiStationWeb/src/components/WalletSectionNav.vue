<template>
  <nav class="wallet-section-nav" aria-label="钱包中心导航">
    <RouterLink to="/wallet" exact-active-class="is-active">账户</RouterLink>
    <RouterLink to="/wallet/recharges" exact-active-class="is-active">TEST 充值</RouterLink>
    <RouterLink to="/wallet/transactions" exact-active-class="is-active">资金流水</RouterLink>
  </nav>
</template>

<script setup lang="ts">
import { RouterLink } from "vue-router";
</script>
