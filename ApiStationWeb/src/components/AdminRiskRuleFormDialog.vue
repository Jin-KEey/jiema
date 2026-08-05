<template>
  <div v-if="open" class="dialog-backdrop" role="presentation">
    <section v-modal-focus class="dialog-card dialog-card--wide" role="dialog" aria-modal="true" :aria-labelledby="titleId">
      <header class="dialog-card__heading"><div><p class="eyebrow">ADMIN 风控规则</p><h2 :id="titleId">{{ isEdit ? `编辑${kindLabel}` : `创建${kindLabel}` }}</h2></div><button class="icon-button" type="button" aria-label="关闭" data-dialog-close :disabled="pending" @click="emit('cancel')">×</button></header>
      <div class="security-note"><span aria-hidden="true">◇</span><div><strong>规则会直接影响请求准入</strong><p>保存使用打开表单时读取的最新 version；冲突或结果未知不会自动覆盖或重放。</p></div></div>
      <ApiErrorAlert :error="error" />
      <form class="admin-catalog-form" @submit.prevent="submit">
        <div class="field"><label for="risk-rule-code">规则编码</label><input id="risk-rule-code" v-model="ruleCode" maxlength="64" :disabled="pending || isEdit" autocomplete="off" /></div>
        <div class="field"><label for="risk-rule-name">规则名称</label><input id="risk-rule-name" v-model="ruleName" maxlength="128" :disabled="pending" /></div>
        <div class="field"><label for="risk-rule-scope">作用范围</label><select id="risk-rule-scope" v-model="scope" :disabled="pending" @change="scopeChanged"><option v-for="value in scopes" :key="value" :value="value">{{ value }}</option></select></div>
        <div class="field"><label for="risk-rule-priority">优先级</label><input id="risk-rule-priority" v-model="priority" inputmode="numeric" :disabled="pending" /></div>
        <div v-if="kind === 'blacklists' && scope !== 'GLOBAL'" class="field admin-catalog-form__full"><label for="risk-rule-subject">主体值</label><input id="risk-rule-subject" v-model="subjectValue" maxlength="64" :disabled="pending" autocomplete="off" :placeholder="subjectPlaceholder" /><p class="field__hint">{{ isEdit && scope === originalScope ? "留空表示保留既有主体哈希；哈希不会回填原值。" : "当前范围要求显式输入新主体。" }}</p></div>
        <div class="field"><label for="risk-rule-method">HTTP 方法</label><input id="risk-rule-method" v-model="httpMethod" maxlength="16" :disabled="pending" placeholder="* 或 GET" /></div>
        <div class="field"><label for="risk-rule-path">路径模板</label><input id="risk-rule-path" v-model="pathPattern" maxlength="256" :disabled="pending" placeholder="/api/orders/**" /></div>
        <template v-if="kind === 'rate-limits'"><div class="field"><label for="risk-rule-limit">窗口限额</label><input id="risk-rule-limit" v-model="limit" inputmode="numeric" :disabled="pending" /></div><div class="field"><label for="risk-rule-window">窗口秒数</label><input id="risk-rule-window" v-model="windowSeconds" inputmode="numeric" :disabled="pending" /></div></template>
        <div class="field"><label for="risk-rule-level">风险级别</label><select id="risk-rule-level" v-model="riskLevel" :disabled="pending"><option v-for="value in levels" :key="value" :value="value">{{ value }}</option></select></div>
        <div v-if="!isEdit" class="field"><label for="risk-rule-status">初始状态</label><select id="risk-rule-status" v-model="status" :disabled="pending"><option value="ACTIVE">ACTIVE</option><option value="DISABLED">DISABLED</option></select></div>
        <div v-if="isEdit" class="field admin-catalog-form__full"><label for="risk-rule-reason">修改原因</label><textarea id="risk-rule-reason" v-model="reason" rows="3" maxlength="255" :disabled="pending"></textarea></div>
        <p v-if="validationMessage" class="field__error admin-catalog-form__full" role="alert">{{ validationMessage }}</p>
        <footer class="dialog-card__actions admin-catalog-form__full"><button class="button button--secondary" type="button" :disabled="pending" @click="emit('cancel')">取消</button><button class="button button--primary" type="submit" :disabled="pending">{{ pending ? "保存中…" : isEdit ? "保存修改" : "确认创建" }}</button></footer>
      </form>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, useId, watch } from "vue";

import type { AdminRiskRuleFormSubmission, AdminRiskRuleItem, AdminRiskRuleKind, RiskLevel, RiskRuleScope, RiskRuleStatus } from "@/api/admin";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";

const props = withDefaults(defineProps<{ open: boolean; kind: AdminRiskRuleKind; item?: AdminRiskRuleItem | null; pending?: boolean; error: unknown }>(), { item: null, pending: false });
const emit = defineEmits<{ cancel: []; submit: [submission: AdminRiskRuleFormSubmission] }>();
const titleId = useId();
const scopes: readonly RiskRuleScope[] = ["GLOBAL", "USER", "IP", "API_CLIENT"];
const levels: readonly RiskLevel[] = ["LOW", "MEDIUM", "HIGH", "CRITICAL"];
const ruleCode = ref(""); const ruleName = ref(""); const scope = ref<RiskRuleScope>("GLOBAL"); const originalScope = ref<RiskRuleScope>("GLOBAL"); const priority = ref("0");
const subjectValue = ref(""); const httpMethod = ref("*"); const pathPattern = ref("/**"); const limit = ref("60"); const windowSeconds = ref("60");
const riskLevel = ref<RiskLevel>("MEDIUM"); const status = ref<RiskRuleStatus>("ACTIVE"); const reason = ref(""); const validationMessage = ref("");
const isEdit = computed(() => Boolean(props.item));
const kindLabel = computed(() => props.kind === "rate-limits" ? "限流规则" : "黑名单规则");
const subjectPlaceholder = computed(() => scope.value === "IP" ? "规范 IPv4 或 IPv6" : "正整数 ID");

watch(() => [props.open, props.kind, props.item] as const, ([open]) => { if (open) reset(); }, { immediate: true });
function reset(): void {
  const item = props.item;
  ruleCode.value = item?.ruleCode ?? ""; ruleName.value = item?.ruleName ?? ""; scope.value = item?.scope ?? "GLOBAL"; originalScope.value = scope.value;
  priority.value = item?.priority ?? "0"; subjectValue.value = ""; httpMethod.value = item?.httpMethod ?? "*"; pathPattern.value = item?.pathPattern ?? "/**";
  limit.value = item && "limit" in item ? item.limit : "60"; windowSeconds.value = item && "windowSeconds" in item ? item.windowSeconds : "60";
  riskLevel.value = item?.riskLevel ?? "MEDIUM"; status.value = item?.status ?? "ACTIVE"; reason.value = ""; validationMessage.value = "";
}
function scopeChanged(): void { subjectValue.value = ""; }
function integer(value: string, minimum: number, maximum: number): number | null { if (!/^\d+$/.test(value)) return null; const parsed = Number(value); return Number.isSafeInteger(parsed) && parsed >= minimum && parsed <= maximum ? parsed : null; }
function validSubject(): boolean {
  const value = subjectValue.value.trim();
  if (scope.value === "GLOBAL") return value === "";
  if (isEdit.value && scope.value === originalScope.value && value === "") return true;
  if (scope.value === "USER" || scope.value === "API_CLIENT") return /^\d+$/.test(value) && value !== "0";
  if (/^(?:\d{1,3}\.){3}\d{1,3}$/.test(value)) return value.split(".").every((part) => Number(part) <= 255);
  return value.includes(":") && /^[0-9A-Fa-f:.]+$/.test(value);
}
function submit(): void {
  const code = ruleCode.value.trim().toUpperCase(); const name = ruleName.value.trim(); const method = httpMethod.value.trim().toUpperCase(); const path = pathPattern.value.trim();
  const parsedPriority = integer(priority.value, 0, 10_000); const parsedLimit = integer(limit.value, 1, 10_000); const parsedWindow = integer(windowSeconds.value, 1, 3_600); const normalizedReason = reason.value.trim();
  if (!/^[A-Z][A-Z0-9_-]{2,63}$/.test(code)) { validationMessage.value = "规则编码需为 3–64 位安全字符并以字母开头。"; return; }
  if (!name || name.length > 128 || !/^(\*|[A-Z]{3,16})$/.test(method) || !path.startsWith("/") || path.length > 256 || parsedPriority === null) { validationMessage.value = "请检查规则名称、优先级、HTTP 方法和路径模板。"; return; }
  if (props.kind === "rate-limits" && (parsedLimit === null || parsedWindow === null)) { validationMessage.value = "限额需为 1–10000，窗口需为 1–3600 秒。"; return; }
  if (props.kind === "blacklists" && !validSubject()) { validationMessage.value = "请按当前范围输入有效主体；GLOBAL 不填写，USER/API_CLIENT 使用正整数 ID，IP 使用规范地址。"; return; }
  if (isEdit.value && (!normalizedReason || normalizedReason.length > 255)) { validationMessage.value = "编辑必须填写 1–255 个字符的原因。"; return; }
  validationMessage.value = "";
  const common = { ruleName: name, scope: scope.value, priority: parsedPriority, httpMethod: method, pathPattern: path, riskLevel: riskLevel.value };
  if (props.kind === "rate-limits") emit("submit", { request: isEdit.value ? { ...common, limit: parsedLimit!, windowSeconds: parsedWindow!, version: props.item!.version, reason: normalizedReason } : { ...common, ruleCode: code, limit: parsedLimit!, windowSeconds: parsedWindow!, status: status.value } });
  else emit("submit", { request: isEdit.value ? { ...common, ...(subjectValue.value.trim() ? { subjectValue: subjectValue.value.trim() } : {}), version: props.item!.version, reason: normalizedReason } : { ...common, ruleCode: code, ...(scope.value === "GLOBAL" ? {} : { subjectValue: subjectValue.value.trim() }), status: status.value } });
}
</script>
