<template>
  <pre class="json-detail" :class="{ 'json-detail--invalid': invalid }">{{ display }}</pre>
</template>

<script setup lang="ts">
import { computed } from "vue";

const props = defineProps<{
  value: string | Readonly<Record<string, unknown>> | null | undefined;
}>();

const parsed = computed(() => {
  if (props.value === null || props.value === undefined || props.value === "") {
    return { invalid: false, display: "无详情" };
  }
  try {
    const value =
      typeof props.value === "string" ? JSON.parse(props.value) : props.value;
    return { invalid: false, display: JSON.stringify(value, null, 2) };
  } catch {
    return { invalid: true, display: "详情格式不可用" };
  }
});

const display = computed(() => parsed.value.display);
const invalid = computed(() => parsed.value.invalid);
</script>
