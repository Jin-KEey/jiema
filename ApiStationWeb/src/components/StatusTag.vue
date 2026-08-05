<template>
  <span class="status-tag" :class="`status-tag--${definition.tone}`">
    {{ definition.label }}
  </span>
</template>

<script setup lang="ts">
import { computed } from "vue";

type StatusTone = "neutral" | "info" | "success" | "warning" | "danger";

interface StatusDefinition {
  label: string;
  tone: StatusTone;
}

const STATUS_CATALOG: Readonly<Record<string, StatusDefinition>> = {
  ACTIVE: { label: "启用", tone: "success" },
  INACTIVE: { label: "停用", tone: "neutral" },
  DISABLED: { label: "已禁用", tone: "neutral" },
  DRAFT: { label: "草稿", tone: "neutral" },
  CREATED: { label: "已创建", tone: "info" },
  ALLOCATING: { label: "分配号码中", tone: "info" },
  NUMBER_ALLOCATED: { label: "已分配号码", tone: "info" },
  WAITING_MESSAGE: { label: "等待短信", tone: "warning" },
  MESSAGE_RECEIVED: { label: "已收到短信", tone: "success" },
  PENDING: { label: "待处理", tone: "warning" },
  COMPLETED: { label: "已完成", tone: "success" },
  PAID: { label: "已支付", tone: "success" },
  CLOSED: { label: "已关闭", tone: "neutral" },
  CANCELLED: { label: "已取消", tone: "neutral" },
  EXPIRED: { label: "已过期", tone: "warning" },
  FAILED: { label: "失败", tone: "danger" },
  REFUNDED: { label: "已退款", tone: "warning" },
  FROZEN: { label: "已冻结", tone: "warning" },
  OPEN: { label: "待处理", tone: "danger" },
  HANDLED: { label: "已处理", tone: "success" },
  IGNORED: { label: "已忽略", tone: "neutral" },
};

const props = defineProps<{
  status: string | null | undefined;
}>();

const definition = computed<StatusDefinition>(() => {
  const normalized = props.status?.trim().toUpperCase();
  return (normalized && STATUS_CATALOG[normalized]) || {
    label: "未知状态",
    tone: "neutral",
  };
});
</script>
