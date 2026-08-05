<template>
  <AppShell title="主数据管理">
    <header class="page-heading">
      <div><p class="eyebrow">ADMIN 主数据</p><h1>{{ resourceLabel }}</h1><p>分页查询和写入均使用既有 ADMIN API；更新、状态修改和删除不会覆盖并发变化。</p></div>
      <button class="button button--primary" type="button" @click="openCreate">创建{{ resourceLabel }}</button>
    </header>
    <AdminSectionNav />

    <div v-if="successMessage" class="alert alert--success" role="status"><span class="alert__icon" aria-hidden="true">✓</span><div><strong>{{ successMessage }}</strong></div></div>
    <div v-if="reconciliationNotice" class="alert alert--warning" role="alert"><span class="alert__icon" aria-hidden="true">!</span><div><strong>{{ reconciliationNotice.title }}</strong><p>{{ reconciliationNotice.detail }}</p></div></div>
    <ApiErrorAlert :error="displayError" />

    <section class="panel filter-panel">
      <form class="filter-grid" :class="{ 'filter-grid--admin-sku': resource === 'skus' }" @submit.prevent="load(0)">
        <div class="field"><label for="admin-catalog-keyword">关键词</label><input id="admin-catalog-keyword" v-model="keyword" maxlength="128" autocomplete="off" /></div>
        <div class="field"><label for="admin-catalog-filter-status">状态</label><select id="admin-catalog-filter-status" v-model="filterStatus"><option value="">全部</option><option v-for="value in allStatuses" :key="value" :value="value">{{ value }}</option></select></div>
        <template v-if="resource === 'skus'">
          <div class="field"><label for="admin-catalog-country-filter">国家</label><select id="admin-catalog-country-filter" v-model="filterCountry"><option value="">全部</option><option v-for="item in countries" :key="item.id" :value="item.id">{{ item.countryCode }} · {{ item.nameCn }}</option></select></div>
          <div class="field"><label for="admin-catalog-service-filter">服务</label><select id="admin-catalog-service-filter" v-model="filterService"><option value="">全部</option><option v-for="item in services" :key="item.id" :value="item.id">{{ item.serviceCode }} · {{ item.serviceName }}</option></select></div>
        </template>
        <div class="filter-actions"><button class="button button--secondary" type="button" @click="clearFilters">清除</button><button class="button button--primary" type="submit">查询</button></div>
      </form>
    </section>

    <PagedTable caption="管理主数据" :items="result.items" :page="result.page" :total-elements="result.totalElements" :total-pages="result.totalPages" :loading="loading" :item-key="(item) => item.id" @page-change="load">
      <template #header><tr><th>{{ resource === 'skus' ? 'SKU' : '编码与名称' }}</th><th v-if="resource === 'skus'">关联</th><th>状态</th><th>排序</th><th>更新时间</th><th class="table-action">操作</th></tr></template>
      <template #row="{ item }">
        <td><strong class="table-primary">{{ primary(item) }}</strong><span class="table-secondary">{{ secondary(item) }}</span></td>
        <td v-if="resource === 'skus'"><span class="table-primary">{{ skuItem(item).countryCode }} / {{ skuItem(item).serviceCode }}</span><span class="table-secondary"><MoneyText :amount="skuItem(item).salePrice" :currency="skuItem(item).currency" /></span></td>
        <td><StatusTag :status="item.status" /></td><td>{{ item.sortNo }}</td><td><DateTimeText :value="item.updatedAt" /></td>
        <td class="table-action"><button class="text-button" type="button" @click="openDetail(item)">详情</button><button class="text-button" type="button" @click="openEdit(item)">编辑</button><button class="text-button" type="button" @click="openAction(item, 'status')">状态</button><button class="text-button text-button--danger" type="button" @click="openAction(item, 'delete')">删除</button></td>
      </template>
    </PagedTable>

    <section v-if="detailItem" class="panel admin-detail-panel" aria-labelledby="admin-catalog-detail-title">
      <div class="panel__heading"><div><p class="eyebrow">最新详情</p><h2 id="admin-catalog-detail-title">{{ primary(detailItem) }}</h2></div><button class="icon-button" type="button" aria-label="关闭详情" @click="detailItem = null">×</button></div>
      <dl class="detail-list"><div v-for="fact in detailFacts(detailItem)" :key="fact.label"><dt>{{ fact.label }}</dt><dd>{{ fact.value }}</dd></div></dl>
    </section>

    <AdminCatalogFormDialog :open="formOpen" :resource="resource" :item="formItem" :countries="countries" :services="services" :pending="formPending" :error="formError" @cancel="closeForm" @submit="handleForm" />
    <AdminEntityActionDialog v-if="actionItem" :open="actionOpen" :kind="actionKind" :entity-name="primary(actionItem)" :current-status="actionItem.status" :statuses="actionStatuses" :pending="actionPending" :error="actionError" @cancel="closeAction" @confirm="handleAction" />
  </AppShell>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";

import {
  adminCountryApi,
  adminServiceApi,
  adminSkuApi,
  type AdminCatalogFormSubmission,
  type AdminCatalogItem,
  type AdminCatalogResource,
  type AdminCountryItem,
  type AdminServiceItem,
  type AdminSkuItem,
  type CountryCreateRequest,
  type CountryUpdateRequest,
  type EntityStatus,
  type ServiceCreateRequest,
  type ServiceUpdateRequest,
  type SkuCreateRequest,
  type SkuStatus,
  type SkuUpdateRequest,
} from "@/api/admin";
import { isOptimisticConflict, isUnknownMutationResult } from "@/api/errors";
import type { PageResult } from "@/api/types";
import AdminCatalogFormDialog from "@/components/AdminCatalogFormDialog.vue";
import AdminEntityActionDialog from "@/components/AdminEntityActionDialog.vue";
import AdminSectionNav from "@/components/AdminSectionNav.vue";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import MoneyText from "@/components/MoneyText.vue";
import PagedTable from "@/components/PagedTable.vue";
import StatusTag from "@/components/StatusTag.vue";
import AppShell from "@/layouts/AppShell.vue";

const props = defineProps<{ resource: AdminCatalogResource }>();
const emptyResult = (): PageResult<AdminCatalogItem> => ({ items: [], page: "0", size: "20", totalElements: "0", totalPages: "0" });
const result = ref(emptyResult());
const countries = ref<AdminCountryItem[]>([]);
const services = ref<AdminServiceItem[]>([]);
const keyword = ref("");
const filterStatus = ref("");
const filterCountry = ref("");
const filterService = ref("");
const loading = ref(false);
const listError = ref<unknown>(null);
const associationError = ref<unknown>(null);
const successMessage = ref("");
const reconciliationNotice = ref<{ title: string; detail: string } | null>(null);
const detailItem = ref<AdminCatalogItem | null>(null);
const formOpen = ref(false);
const formItem = ref<AdminCatalogItem | null>(null);
const formPending = ref(false);
const formError = ref<unknown>(null);
const actionOpen = ref(false);
const actionItem = ref<AdminCatalogItem | null>(null);
const actionKind = ref<"status" | "delete">("status");
const actionPending = ref(false);
const actionError = ref<unknown>(null);
const resourceLabel = computed(() => ({ countries: "国家或地区", services: "服务项目", skus: "商品 SKU" })[props.resource]);
const allStatuses = computed(() => props.resource === "skus" ? ["DRAFT", "ACTIVE", "INACTIVE"] : ["ACTIVE", "INACTIVE"]);
const actionStatuses = computed(() => allStatuses.value.filter((value) => value !== actionItem.value?.status));
const displayError = computed(() => listError.value ?? associationError.value);

onMounted(() => void initialize());
watch(() => props.resource, () => void initialize());

async function initialize(): Promise<void> {
  keyword.value = ""; filterStatus.value = ""; filterCountry.value = ""; filterService.value = ""; detailItem.value = null;
  associationError.value = null;
  if (props.resource === "skus") await loadAssociations();
  await load(0);
}

async function loadAssociations(): Promise<void> {
  associationError.value = null;
  try {
    const [countryPage, servicePage] = await Promise.all([
      adminCountryApi.search({ status: "ACTIVE", page: 0, size: 100 }),
      adminServiceApi.search({ status: "ACTIVE", page: 0, size: 100 }),
    ]);
    countries.value = countryPage.items;
    services.value = servicePage.items;
  } catch (error) { associationError.value = error; }
}

async function load(page = 0): Promise<void> {
  loading.value = true; listError.value = null;
  try {
    if (props.resource === "countries") result.value = await adminCountryApi.search({ keyword: keyword.value.trim() || undefined, status: filterStatus.value || undefined, page, size: 20 });
    else if (props.resource === "services") result.value = await adminServiceApi.search({ keyword: keyword.value.trim() || undefined, status: filterStatus.value || undefined, page, size: 20 });
    else result.value = await adminSkuApi.search({ keyword: keyword.value.trim() || undefined, status: filterStatus.value || undefined, countryId: filterCountry.value || undefined, serviceId: filterService.value || undefined, page, size: 20 });
  } catch (error) { listError.value = error; } finally { loading.value = false; }
}

function clearFilters(): void { keyword.value = ""; filterStatus.value = ""; filterCountry.value = ""; filterService.value = ""; void load(0); }
function openCreate(): void { formItem.value = null; formError.value = null; reconciliationNotice.value = null; successMessage.value = ""; formOpen.value = true; }
async function openDetail(item: AdminCatalogItem): Promise<void> { listError.value = null; try { detailItem.value = await getEntity(item.id); } catch (error) { detailItem.value = null; listError.value = error; } }
async function openEdit(item: AdminCatalogItem): Promise<void> { formError.value = null; try { formItem.value = await getEntity(item.id); formOpen.value = true; } catch (error) { listError.value = error; } }
function closeForm(): void { if (!formPending.value) { formOpen.value = false; formError.value = null; formItem.value = null; } }
async function openAction(item: AdminCatalogItem, kind: "status" | "delete"): Promise<void> {
  actionError.value = null; reconciliationNotice.value = null; successMessage.value = ""; listError.value = null;
  try { actionItem.value = await getEntity(item.id); actionKind.value = kind; actionOpen.value = true; }
  catch (error) { actionItem.value = null; listError.value = error; }
}
function closeAction(): void { if (!actionPending.value) { actionOpen.value = false; actionError.value = null; actionItem.value = null; } }

async function getEntity(id: string): Promise<AdminCatalogItem> {
  if (props.resource === "countries") return adminCountryApi.get(id);
  if (props.resource === "services") return adminServiceApi.get(id);
  return adminSkuApi.get(id);
}

async function handleForm({ request }: AdminCatalogFormSubmission): Promise<void> {
  if (formPending.value) return;
  formPending.value = true; formError.value = null;
  const editing = formItem.value;
  try {
    let saved: AdminCatalogItem;
    if (props.resource === "countries") saved = editing ? await adminCountryApi.update(editing.id, request as CountryUpdateRequest) : await adminCountryApi.create(request as CountryCreateRequest);
    else if (props.resource === "services") saved = editing ? await adminServiceApi.update(editing.id, request as ServiceUpdateRequest) : await adminServiceApi.create(request as ServiceCreateRequest);
    else saved = editing ? await adminSkuApi.update(editing.id, request as SkuUpdateRequest) : await adminSkuApi.create(request as SkuCreateRequest);
    formOpen.value = false; formItem.value = null; detailItem.value = saved; successMessage.value = `${primary(saved)} 已保存。`; await load(0);
  } catch (error) {
    if ((!editing && isUnknownMutationResult(error)) || (editing && (isOptimisticConflict(error) || isUnknownMutationResult(error)))) {
      formOpen.value = false; formItem.value = null;
      reconciliationNotice.value = editing
        ? { title: "保存结果需要重新确认", detail: "已刷新最新主数据，不会自动覆盖或再次提交；请查看详情后显式决定。" }
        : { title: "创建结果尚未确认", detail: "已刷新列表，请按编码人工核对，不要直接重复创建。" };
      await load(0);
    } else formError.value = error;
  } finally { formPending.value = false; }
}

async function handleAction(value: { status?: string; reason: string }): Promise<void> {
  const item = actionItem.value;
  if (!item || actionPending.value) return;
  actionPending.value = true; actionError.value = null;
  try {
    if (actionKind.value === "delete") {
      if (props.resource === "countries") await adminCountryApi.delete(item.id, { version: item.version, reason: value.reason });
      else if (props.resource === "services") await adminServiceApi.delete(item.id, { version: item.version, reason: value.reason });
      else await adminSkuApi.delete(item.id, { version: item.version, reason: value.reason });
      successMessage.value = `${primary(item)} 已删除。`; detailItem.value = null;
    } else {
      let saved: AdminCatalogItem;
      if (props.resource === "countries") saved = await adminCountryApi.changeStatus(item.id, { status: value.status as EntityStatus, version: item.version, reason: value.reason });
      else if (props.resource === "services") saved = await adminServiceApi.changeStatus(item.id, { status: value.status as EntityStatus, version: item.version, reason: value.reason });
      else saved = await adminSkuApi.changeStatus(item.id, { status: value.status as SkuStatus, version: item.version, reason: value.reason });
      detailItem.value = saved; successMessage.value = `${primary(saved)} 状态已更新。`;
    }
    actionOpen.value = false; actionItem.value = null; await load(0);
  } catch (error) {
    if (isOptimisticConflict(error) || isUnknownMutationResult(error)) {
      actionOpen.value = false; actionItem.value = null;
      reconciliationNotice.value = { title: actionKind.value === "delete" ? "删除结果尚未确认" : "状态结果尚未确认", detail: "已刷新最新数据且不会自动重放。请核对记录、状态和 version 后显式决定。" };
      await load(0);
    } else actionError.value = error;
  } finally { actionPending.value = false; }
}

function primary(item: AdminCatalogItem): string { return "skuCode" in item ? item.skuCode : "nameCn" in item ? `${item.countryCode} · ${item.nameCn}` : `${item.serviceCode} · ${item.serviceName}`; }
function secondary(item: AdminCatalogItem): string { return "skuCode" in item ? `${item.operatorCode} · v${item.version}` : "nameCn" in item ? item.nameEn ?? item.dialCode ?? "—" : item.platformName ?? "—"; }
function skuItem(item: AdminCatalogItem): AdminSkuItem { return item as AdminSkuItem; }
function detailFacts(item: AdminCatalogItem): Array<{ label: string; value: string }> {
  const common = [{ label: "ID", value: item.id }, { label: "状态", value: item.status }, { label: "版本", value: item.version }, { label: "排序", value: item.sortNo }, { label: "创建时间", value: item.createdAt }, { label: "更新时间", value: item.updatedAt }];
  if ("skuCode" in item) return [{ label: "SKU 编码", value: item.skuCode }, { label: "国家", value: `${item.countryCode} · ${item.countryName}` }, { label: "服务", value: `${item.serviceCode} · ${item.serviceName}` }, { label: "运营商", value: item.operatorCode }, { label: "销售价格", value: `${item.salePrice} ${item.currency}` }, { label: "有效秒数", value: item.validitySeconds }, { label: "每日限额", value: item.dailyLimitPerUser ?? "不限" }, ...common];
  if ("nameCn" in item) return [{ label: "国家编码", value: item.countryCode }, { label: "中文名称", value: item.nameCn }, { label: "英文名称", value: item.nameEn ?? "—" }, { label: "国际区号", value: item.dialCode ?? "—" }, { label: "图标 URL", value: item.iconUrl ?? "—" }, ...common];
  return [{ label: "服务编码", value: item.serviceCode }, { label: "服务名称", value: item.serviceName }, { label: "平台名称", value: item.platformName ?? "—" }, { label: "说明", value: item.description ?? "—" }, { label: "图标 URL", value: item.iconUrl ?? "—" }, ...common];
}
</script>
