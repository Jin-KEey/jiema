<template>
  <div v-if="visible" class="dialog-backdrop" role="presentation">
    <section
      v-modal-focus
      class="dialog-card"
      role="dialog"
      aria-modal="true"
      :aria-labelledby="titleId"
    >
      <header class="dialog-card__heading">
        <div>
          <p class="eyebrow">仅展示一次</p>
          <h2 :id="titleId">保存 Client Secret</h2>
        </div>
      </header>
      <div class="security-note">
        <span aria-hidden="true">◇</span>
        <div>
          <strong>关闭后无法再次查看</strong>
          <p>请立即保存到受控的 Secret Manager，浏览器不会持久化此值。</p>
        </div>
      </div>
      <dl class="secret-detail">
        <div>
          <dt>客户端名称</dt>
          <dd>{{ clientName }}</dd>
        </div>
        <div>
          <dt>Client ID</dt>
          <dd><code>{{ clientId }}</code></dd>
        </div>
      </dl>
      <label class="secret-value">
        <span>Client Secret</span>
        <textarea readonly rows="3" :value="displayedSecret"></textarea>
      </label>
      <p v-if="copied" class="field__hint" role="status">已复制到剪贴板。</p>
      <p v-if="copyFailed" class="field__error" role="alert">
        无法访问剪贴板，请先显示后手动复制。
      </p>
      <footer class="dialog-card__actions">
        <button class="button button--secondary" type="button" @click="revealed = !revealed">
          {{ revealed ? "隐藏 Secret" : "显示 Secret" }}
        </button>
        <button class="button button--secondary" type="button" @click="copy">
          复制 Secret
        </button>
        <button class="button button--primary" type="button" data-dialog-close @click="close">
          我已安全保存并关闭
        </button>
      </footer>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, useId } from "vue";

const emit = defineEmits<{
  close: [];
}>();

const titleId = useId();
const visible = ref(false);
const clientName = ref("");
const clientId = ref("");
const secret = ref("");
const copied = ref(false);
const copyFailed = ref(false);
const revealed = ref(false);
const displayedSecret = computed(() =>
  revealed.value ? secret.value : "•".repeat(24),
);

function show(details: {
  clientName: string;
  clientId: string;
  clientSecret: string;
}): void {
  clientName.value = details.clientName;
  clientId.value = details.clientId;
  secret.value = details.clientSecret;
  copied.value = false;
  copyFailed.value = false;
  revealed.value = false;
  visible.value = true;
}

async function copy(): Promise<void> {
  if (!secret.value || !navigator.clipboard) {
    copyFailed.value = true;
    return;
  }
  try {
    await navigator.clipboard.writeText(secret.value);
    copied.value = true;
    copyFailed.value = false;
  } catch {
    copied.value = false;
    copyFailed.value = true;
  }
}

function close(): void {
  visible.value = false;
  clientName.value = "";
  clientId.value = "";
  secret.value = "";
  copied.value = false;
  copyFailed.value = false;
  revealed.value = false;
  emit("close");
}

defineExpose({ show });
</script>
