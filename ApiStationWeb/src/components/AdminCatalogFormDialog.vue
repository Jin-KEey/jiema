<template>
  <div v-if="open" class="dialog-backdrop" role="presentation">
    <section v-modal-focus class="dialog-card dialog-card--wide" role="dialog" aria-modal="true" :aria-labelledby="titleId">
      <header class="dialog-card__heading">
        <div><p class="eyebrow">ADMIN 主数据</p><h2 :id="titleId">{{ isEdit ? `编辑${resourceLabel}` : `创建${resourceLabel}` }}</h2></div>
        <button class="icon-button" type="button" aria-label="关闭" data-dialog-close :disabled="pending" @click="emit('cancel')">×</button>
      </header>
      <div class="security-note"><span aria-hidden="true">◇</span><div><strong>后端权限、CSRF 与乐观锁仍是最终边界</strong><p>创建结果未知不会自动重放；编辑始终提交打开表单时读取的 version。</p></div></div>
      <ApiErrorAlert :error="error" />

      <form class="admin-catalog-form" @submit.prevent="submit">
        <div class="field">
          <label for="admin-catalog-code">{{ resource === 'skus' ? 'SKU 编码' : resource === 'countries' ? '国家编码' : '服务编码' }}</label>
          <input id="admin-catalog-code" v-model="code" autocomplete="off" :maxlength="resource === 'countries' ? 8 : resource === 'services' ? 64 : 96" :disabled="pending" />
          <p v-if="fieldError === 'code'" class="field__error">编码需以字母或数字开头，只含字母、数字、下划线和连字符。</p>
        </div>

        <template v-if="resource === 'countries'">
          <div class="field"><label for="admin-country-name-cn">中文名称</label><input id="admin-country-name-cn" v-model="primaryName" maxlength="128" :disabled="pending" /></div>
          <div class="field"><label for="admin-country-name-en">英文名称 <span>可选</span></label><input id="admin-country-name-en" v-model="secondaryName" maxlength="128" :disabled="pending" /></div>
          <div class="field"><label for="admin-country-dial">国际区号 <span>可选</span></label><input id="admin-country-dial" v-model="dialCode" maxlength="16" placeholder="+86" :disabled="pending" /><p v-if="fieldError === 'dial'" class="field__error">区号必须为 + 后 1–6 位数字，首位不能为 0。</p></div>
        </template>

        <template v-else-if="resource === 'services'">
          <div class="field"><label for="admin-service-name">服务名称</label><input id="admin-service-name" v-model="primaryName" maxlength="128" :disabled="pending" /></div>
          <div class="field"><label for="admin-service-platform">平台名称 <span>可选</span></label><input id="admin-service-platform" v-model="secondaryName" maxlength="128" :disabled="pending" /></div>
          <div class="field admin-catalog-form__full"><label for="admin-service-description">说明 <span>可选</span></label><textarea id="admin-service-description" v-model="description" rows="3" maxlength="512" :disabled="pending"></textarea></div>
        </template>

        <template v-else>
          <div class="field"><label for="admin-sku-country">国家</label><select id="admin-sku-country" v-model="countryId" :disabled="pending"><option value="">请选择</option><option v-for="country in countryOptions" :key="country.id" :value="country.id">{{ country.countryCode }} · {{ country.nameCn }}</option></select></div>
          <div class="field"><label for="admin-sku-service">服务</label><select id="admin-sku-service" v-model="serviceId" :disabled="pending"><option value="">请选择</option><option v-for="service in serviceOptions" :key="service.id" :value="service.id">{{ service.serviceCode }} · {{ service.serviceName }}</option></select></div>
          <div class="field"><label for="admin-sku-operator">运营商编码</label><input id="admin-sku-operator" v-model="operatorCode" maxlength="64" :disabled="pending" /></div>
          <div class="field"><label for="admin-sku-price">销售价格</label><input id="admin-sku-price" v-model="salePrice" inputmode="decimal" :disabled="pending" /><p v-if="fieldError === 'price'" class="field__error">价格使用普通十进制，整数最多 15 位、小数最多 4 位，可为 0。</p></div>
          <div class="field"><label for="admin-sku-currency">币种</label><input id="admin-sku-currency" v-model="currency" maxlength="3" :disabled="pending" /></div>
          <div class="field"><label for="admin-sku-validity">有效秒数</label><input id="admin-sku-validity" v-model="validitySeconds" inputmode="numeric" :disabled="pending" /></div>
          <div class="field"><label for="admin-sku-daily-limit">用户每日限额 <span>可选</span></label><input id="admin-sku-daily-limit" v-model="dailyLimit" inputmode="numeric" :disabled="pending" /></div>
        </template>

        <div v-if="resource !== 'skus'" class="field"><label for="admin-catalog-icon">图标 URL <span>可选</span></label><input id="admin-catalog-icon" v-model="iconUrl" maxlength="512" :disabled="pending" /><p v-if="fieldError === 'icon'" class="field__error">只允许 HTTP(S) URL。</p></div>
        <div class="field"><label for="admin-catalog-sort">排序号</label><input id="admin-catalog-sort" v-model="sortNo" inputmode="numeric" :disabled="pending" /></div>
        <div v-if="!isEdit" class="field"><label for="admin-catalog-status">初始状态</label><select id="admin-catalog-status" v-model="status" :disabled="pending"><option v-for="value in statusOptions" :key="value" :value="value">{{ value }}</option></select></div>
        <div v-if="isEdit" class="field admin-catalog-form__full"><label for="admin-catalog-reason">修改原因</label><textarea id="admin-catalog-reason" v-model="reason" rows="3" maxlength="255" :disabled="pending"></textarea><p v-if="fieldError === 'reason'" class="field__error">请输入 1–255 个字符的原因。</p></div>
        <p v-if="fieldError === 'required'" class="field__error admin-catalog-form__full">请完整填写所有必填字段，并确保数值为有效正整数或非负整数。</p>
        <footer class="dialog-card__actions admin-catalog-form__full"><button class="button button--secondary" type="button" :disabled="pending" @click="emit('cancel')">取消</button><button class="button button--primary" type="submit" :disabled="pending">{{ pending ? "保存中…" : isEdit ? "保存修改" : "确认创建" }}</button></footer>
      </form>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, useId, watch } from "vue";

import type {
  AdminCatalogFormSubmission,
  AdminCatalogItem,
  AdminCatalogResource,
  AdminCountryItem,
  AdminServiceItem,
} from "@/api/admin";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";

const props = withDefaults(defineProps<{
  open: boolean;
  resource: AdminCatalogResource;
  item?: AdminCatalogItem | null;
  countries?: readonly AdminCountryItem[];
  services?: readonly AdminServiceItem[];
  pending?: boolean;
  error: unknown;
}>(), { item: null, countries: () => [], services: () => [], pending: false });
const emit = defineEmits<{ cancel: []; submit: [submission: AdminCatalogFormSubmission] }>();
const titleId = useId();
const code = ref("");
const primaryName = ref("");
const secondaryName = ref("");
const dialCode = ref("");
const description = ref("");
const iconUrl = ref("");
const sortNo = ref("0");
const status = ref("ACTIVE");
const countryId = ref("");
const serviceId = ref("");
const operatorCode = ref("DEFAULT");
const salePrice = ref("0.0000");
const currency = ref("CNY");
const validitySeconds = ref("1200");
const dailyLimit = ref("");
const reason = ref("");
const fieldError = ref<"code" | "dial" | "price" | "icon" | "reason" | "required" | null>(null);
const isEdit = computed(() => Boolean(props.item));
const resourceLabel = computed(() => ({ countries: "国家或地区", services: "服务项目", skus: "商品 SKU" })[props.resource]);
const statusOptions = computed(() => props.resource === "skus" ? ["DRAFT", "ACTIVE", "INACTIVE"] : ["ACTIVE", "INACTIVE"]);

const countryOptions = computed(() => mergeCurrentCountry(props.countries));
const serviceOptions = computed(() => mergeCurrentService(props.services));

watch(() => [props.open, props.resource, props.item] as const, ([open]) => {
  if (open) reset();
}, { immediate: true });

function reset(): void {
  const item = props.item;
  code.value = item ? ("skuCode" in item ? item.skuCode : "nameCn" in item ? item.countryCode : item.serviceCode) : "";
  primaryName.value = item && "nameCn" in item ? item.nameCn : item && "serviceName" in item ? item.serviceName : "";
  secondaryName.value = item && "nameEn" in item ? item.nameEn ?? "" : item && "platformName" in item ? item.platformName ?? "" : "";
  dialCode.value = item && "dialCode" in item ? item.dialCode ?? "" : "";
  description.value = item && "description" in item ? item.description ?? "" : "";
  iconUrl.value = item && "iconUrl" in item ? item.iconUrl ?? "" : "";
  sortNo.value = item?.sortNo ?? "0";
  status.value = item?.status ?? (props.resource === "skus" ? "DRAFT" : "ACTIVE");
  countryId.value = item && "countryId" in item ? item.countryId : "";
  serviceId.value = item && "serviceId" in item ? item.serviceId : "";
  operatorCode.value = item && "operatorCode" in item ? item.operatorCode : "DEFAULT";
  salePrice.value = item && "salePrice" in item ? item.salePrice : "0.0000";
  currency.value = item && "currency" in item ? item.currency : "CNY";
  validitySeconds.value = item && "validitySeconds" in item ? item.validitySeconds : "1200";
  dailyLimit.value = item && "dailyLimitPerUser" in item ? item.dailyLimitPerUser ?? "" : "";
  reason.value = "";
  fieldError.value = null;
}

function mergeCurrentCountry(values: readonly AdminCountryItem[]): AdminCountryItem[] {
  const result = [...values];
  const item = props.item;
  if (item && "countryId" in item && !result.some((entry) => entry.id === item.countryId)) {
    result.push({ id: item.countryId, countryCode: item.countryCode, nameCn: item.countryName, dialCode: null, nameEn: null, iconUrl: null, sortNo: "0", status: "INACTIVE", version: "0", createdAt: item.createdAt, updatedAt: item.updatedAt });
  }
  return result;
}

function mergeCurrentService(values: readonly AdminServiceItem[]): AdminServiceItem[] {
  const result = [...values];
  const item = props.item;
  if (item && "serviceId" in item && !result.some((entry) => entry.id === item.serviceId)) {
    result.push({ id: item.serviceId, serviceCode: item.serviceCode, serviceName: item.serviceName, platformName: null, description: null, iconUrl: null, sortNo: "0", status: "INACTIVE", version: "0", createdAt: item.createdAt, updatedAt: item.updatedAt });
  }
  return result;
}

function integer(value: string, positive: boolean): number | null {
  if (!/^\d+$/.test(value)) return null;
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) && parsed <= 2_147_483_647 && (positive ? parsed > 0 : parsed >= 0) ? parsed : null;
}

function optional(value: string): string | undefined {
  return value.trim() || undefined;
}

function submit(): void {
  const normalizedCode = code.value.trim().toUpperCase();
  const max = props.resource === "countries" ? 8 : props.resource === "services" ? 64 : 96;
  if (normalizedCode.length < 2 || normalizedCode.length > max || !/^[A-Z0-9][A-Z0-9_-]+$/.test(normalizedCode)) {
    fieldError.value = "code";
    return;
  }
  const sort = integer(sortNo.value, false);
  if (sort === null) { fieldError.value = "required"; return; }
  if (isEdit.value && (!reason.value.trim() || reason.value.trim().length > 255)) { fieldError.value = "reason"; return; }
  const base = { sortNo: sort };
  if (props.resource === "countries") {
    if (!primaryName.value.trim()) { fieldError.value = "required"; return; }
    if (dialCode.value.trim() && !/^\+[1-9]\d{0,5}$/.test(dialCode.value.trim())) { fieldError.value = "dial"; return; }
    if (iconUrl.value.trim() && !/^https?:\/\/\S+$/.test(iconUrl.value.trim())) { fieldError.value = "icon"; return; }
    const fields = { ...base, countryCode: normalizedCode, nameCn: primaryName.value.trim(), dialCode: optional(dialCode.value), nameEn: optional(secondaryName.value), iconUrl: optional(iconUrl.value) };
    emit("submit", { request: isEdit.value ? { ...fields, version: props.item!.version, reason: reason.value.trim() } : { ...fields, status: status.value as "ACTIVE" | "INACTIVE" } });
    return;
  }
  if (props.resource === "services") {
    if (!primaryName.value.trim()) { fieldError.value = "required"; return; }
    if (iconUrl.value.trim() && !/^https?:\/\/\S+$/.test(iconUrl.value.trim())) { fieldError.value = "icon"; return; }
    const fields = { ...base, serviceCode: normalizedCode, serviceName: primaryName.value.trim(), platformName: optional(secondaryName.value), description: optional(description.value), iconUrl: optional(iconUrl.value) };
    emit("submit", { request: isEdit.value ? { ...fields, version: props.item!.version, reason: reason.value.trim() } : { ...fields, status: status.value as "ACTIVE" | "INACTIVE" } });
    return;
  }
  const validity = integer(validitySeconds.value, true);
  const limit = dailyLimit.value ? integer(dailyLimit.value, true) : undefined;
  const price = salePrice.value.trim();
  if (!/^\d{1,15}(?:\.\d{1,4})?$/.test(price)) { fieldError.value = "price"; return; }
  if (!countryId.value || !serviceId.value || !operatorCode.value.trim() || !/^[A-Za-z0-9][A-Za-z0-9_-]{1,63}$/.test(operatorCode.value.trim()) || !/^[A-Za-z]{3}$/.test(currency.value.trim()) || validity === null || limit === null) {
    fieldError.value = "required";
    return;
  }
  const fields = { ...base, skuCode: normalizedCode, countryId: countryId.value, serviceId: serviceId.value, operatorCode: operatorCode.value.trim().toUpperCase(), salePrice: price, currency: currency.value.trim().toUpperCase(), validitySeconds: validity, ...(limit ? { dailyLimitPerUser: limit } : {}) };
  emit("submit", { request: isEdit.value ? { ...fields, version: props.item!.version, reason: reason.value.trim() } : { ...fields, status: status.value as "DRAFT" | "ACTIVE" | "INACTIVE" } });
}
</script>
