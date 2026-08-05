<template>
  <time :datetime="value || undefined">{{ display }}</time>
</template>

<script setup lang="ts">
import { computed } from "vue";

import { formatShanghaiDateTime } from "@/utils/format";

const props = defineProps<{
  value: string | null | undefined;
}>();

const display = computed(() => formatShanghaiDateTime(props.value));
</script>
