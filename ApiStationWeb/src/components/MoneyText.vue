<template>
  <span class="money-text">{{ display }}</span>
</template>

<script setup lang="ts">
import { computed } from "vue";

import { formatMoney } from "@/utils/format";

const props = defineProps<{
  amount: string | null | undefined;
  currency?: string | null;
}>();

const display = computed(() => formatMoney(props.amount, props.currency));
</script>
