<template>
  <div v-if="error" class="alert alert--error" role="alert">
    <span class="alert__icon" aria-hidden="true">!</span>
    <div>
      <strong>{{ message }}</strong>
      <p v-if="applicationError?.requestId">
        请求标识：<code>{{ applicationError.requestId }}</code>
      </p>
      <p v-if="applicationError?.retryAfter">
        建议等待 {{ applicationError.retryAfter }} 秒后重试。
      </p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";

import {
  isApplicationError,
  userMessageFor,
} from "@/api/errors";

const props = defineProps<{
  error: unknown;
}>();

const applicationError = computed(() =>
  isApplicationError(props.error) ? props.error : null,
);
const message = computed(() => userMessageFor(props.error));
</script>
