<template>
  <div class="field">
    <div class="field__label-row">
      <label :for="id">{{ label }}</label>
      <slot name="hint" />
    </div>
    <div class="password-input" :class="{ 'is-invalid': error }">
      <input
        :id="id"
        v-model="model"
        :type="visible ? 'text' : 'password'"
        :name="name"
        :autocomplete="autocomplete"
        :maxlength="maxlength"
        :aria-invalid="Boolean(error)"
        :aria-describedby="error ? `${id}-error` : undefined"
        :disabled="disabled"
        required
      />
      <button
        type="button"
        class="password-input__toggle"
        :aria-label="visible ? '隐藏密码' : '显示密码'"
        :disabled="disabled"
        @click="visible = !visible"
      >
        {{ visible ? "隐藏" : "显示" }}
      </button>
    </div>
    <p v-if="error" :id="`${id}-error`" class="field__error">
      {{ error }}
    </p>
  </div>
</template>

<script setup lang="ts">
import { ref } from "vue";

withDefaults(
  defineProps<{
    id: string;
    name: string;
    label: string;
    autocomplete: string;
    error?: string | null;
    maxlength?: number;
    disabled?: boolean;
  }>(),
  {
    error: null,
    maxlength: 72,
    disabled: false,
  },
);

const model = defineModel<string>({ required: true });
const visible = ref(false);
</script>
