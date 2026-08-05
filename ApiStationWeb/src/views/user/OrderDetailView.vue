<template>
  <AppShell title="订单详情">
    <header class="page-heading">
      <div>
        <p class="eyebrow">订单中心</p>
        <h1>订单详情</h1>
        <p v-if="order"><code>{{ order.orderNo }}</code></p>
        <p v-else>正在读取本人订单信息。</p>
      </div>
      <div class="heading-actions">
        <RouterLink class="button button--secondary" to="/orders">返回订单列表</RouterLink>
        <button class="button button--secondary" type="button" :disabled="detailLoading" @click="manualRefresh">
          {{ detailLoading ? "刷新中…" : "刷新状态" }}
        </button>
      </div>
    </header>

    <ApiErrorAlert :error="detailError" />
    <section v-if="detailLoading && !order" class="panel detail-loading" role="status">正在加载订单…</section>

    <template v-if="order">
      <section class="order-summary-grid">
        <article class="panel order-summary-card order-summary-card--primary">
          <p class="eyebrow">当前状态</p>
          <div class="order-status-line">
            <StatusTag :status="order.status" />
            <span v-if="polling.active" class="live-indicator"><i></i> 自动刷新中</span>
            <span v-else class="live-indicator live-indicator--idle">自动刷新已停止</span>
          </div>
          <h2>{{ order.skuName }}</h2>
          <p>{{ statusGuidance(order.status) }}</p>
          <div class="order-summary-card__amount">
            <span>订单金额</span>
            <MoneyText :amount="order.salePrice" :currency="order.currency" />
          </div>
        </article>

        <article class="panel order-facts-card">
          <dl class="detail-list">
            <div><dt>国家 / 服务</dt><dd>{{ order.countryCode }} / {{ order.serviceCode }}</dd></div>
            <div><dt>创建时间</dt><dd><DateTimeText :value="order.createdAt" /></dd></div>
            <div><dt>有效截止</dt><dd><DateTimeText :value="order.expiresAt" /></dd></div>
            <div><dt>最后更新</dt><dd><DateTimeText :value="order.updatedAt" /></dd></div>
            <div><dt>数据版本</dt><dd>{{ order.version }}</dd></div>
          </dl>
          <button
            v-if="isCancellableOrderStatus(order.status)"
            class="button button--danger button--wide"
            type="button"
            @click="cancelDialogOpen = true"
          >
            取消订单
          </button>
        </article>
      </section>

      <div v-if="pollError" class="panel inline-state inline-state--warning">
        <div>
          <strong>{{ pollingStopped ? "自动刷新已停止" : "本次自动刷新失败" }}</strong>
          <p>{{ pollingStopped ? "连续刷新失败达到上限，请检查网络后手动刷新。" : "系统会按退避间隔继续尝试，不会并发重复请求。" }}</p>
        </div>
        <button class="button button--secondary" type="button" @click="manualRefresh">手动刷新</button>
      </div>

      <ApiErrorAlert :error="cancelError" />
      <div v-if="cancelResolution" class="alert alert--warning" role="status">
        <span class="alert__icon" aria-hidden="true">!</span>
        <div><strong>已重新核对订单状态</strong><p>{{ cancelResolution }}</p></div>
      </div>

      <section class="panel message-gap-card">
        <span class="message-gap-card__icon" aria-hidden="true">◇</span>
        <div>
          <p class="eyebrow">短信与验证码</p>
          <h2>网站读取接口尚未提供</h2>
          <p>当前页面只展示订单状态。浏览器不会调用客户 HMAC OpenAPI，也不会尝试读取内部号码、短信或验证码。</p>
        </div>
      </section>

      <section class="order-history-section">
        <div class="panel__heading">
          <div><p class="eyebrow">状态时间线</p><h2>订单历史</h2></div>
        </div>
        <ApiErrorAlert :error="historyError" />
        <PagedTable
          caption="订单状态历史"
          :items="history.items"
          :page="history.page"
          :total-elements="history.totalElements"
          :total-pages="history.totalPages"
          :loading="historyLoading"
          empty-title="暂无状态历史"
          :item-key="(item, index) => `${item.createdAt}-${item.reasonCode}-${index}`"
          @page-change="loadHistory"
        >
          <template #header>
            <tr>
              <th scope="col">时间</th>
              <th scope="col">状态变化</th>
              <th scope="col">原因</th>
              <th scope="col">操作方</th>
            </tr>
          </template>
          <template #row="{ item }">
            <td><DateTimeText :value="item.createdAt" /></td>
            <td>
              <span class="history-transition">
                {{ item.fromStatus ? statusLabel(item.fromStatus) : "初始" }}
                <span aria-hidden="true">→</span>
                {{ statusLabel(item.toStatus) }}
              </span>
            </td>
            <td><strong class="table-primary">{{ historyReason(item) }}</strong><small class="table-secondary">{{ item.reasonCode }}</small></td>
            <td>{{ operatorLabel(item.operatorType) }}</td>
          </template>
        </PagedTable>
      </section>
    </template>

    <DangerConfirmDialog
      :open="cancelDialogOpen"
      title="取消当前订单"
      description="取消会按后端状态机解冻仍被占用的资金。提交后若结果未知，页面只会重查状态，不会自动再次取消。"
      confirm-label="确认取消订单"
      :pending="cancelPending"
      @cancel="cancelDialogOpen = false"
      @confirm="confirmCancel"
    />
  </AppShell>
</template>

<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { RouterLink, useRoute } from "vue-router";

import { isApplicationError } from "@/api/errors";
import {
  cancelOrder,
  getOrder,
  getOrderHistory,
  isCancellableOrderStatus,
  type OrderStatus,
  type OrderStatusHistoryItem,
  type OrderStatusHistoryPage,
  type OrderView,
} from "@/api/order";
import ApiErrorAlert from "@/components/ApiErrorAlert.vue";
import DangerConfirmDialog from "@/components/DangerConfirmDialog.vue";
import DateTimeText from "@/components/DateTimeText.vue";
import MoneyText from "@/components/MoneyText.vue";
import PagedTable from "@/components/PagedTable.vue";
import StatusTag from "@/components/StatusTag.vue";
import { useOrderPolling } from "@/composables/useOrderPolling";
import AppShell from "@/layouts/AppShell.vue";

const EMPTY_HISTORY: OrderStatusHistoryPage = {
  orderNo: "",
  items: [],
  page: "0",
  size: "20",
  totalElements: "0",
  totalPages: "0",
};

const route = useRoute();
const orderNo = computed(() => {
  const value = route.params.orderNo;
  return Array.isArray(value) ? (value[0] ?? "") : (value ?? "");
});
const order = ref<OrderView | null>(null);
const history = ref<OrderStatusHistoryPage>({ ...EMPTY_HISTORY });
const detailLoading = ref(false);
const historyLoading = ref(false);
const detailError = ref<unknown>(null);
const historyError = ref<unknown>(null);
const pollError = ref<unknown>(null);
const pollingStopped = ref(false);
const cancelDialogOpen = ref(false);
const cancelPending = ref(false);
const cancelError = ref<unknown>(null);
const cancelResolution = ref("");
let detailRequest = 0;
let historyRequest = 0;

const polling = useOrderPolling({
  fetchOrder: () => getOrder(orderNo.value),
  onOrder: (next) => {
    const changed = order.value?.version !== next.version;
    order.value = next;
    pollError.value = null;
    pollingStopped.value = false;
    if (changed) {
      void loadHistory(safePage(history.value.page));
    }
  },
  onError: (error, finalAttempt) => {
    pollError.value = error;
    pollingStopped.value = finalAttempt;
  },
});

watch(
  orderNo,
  async (value) => {
    polling.stop();
    order.value = null;
    history.value = { ...EMPTY_HISTORY, orderNo: value };
    detailError.value = null;
    historyError.value = null;
    pollError.value = null;
    cancelError.value = null;
    cancelResolution.value = "";
    await Promise.all([loadDetail(true), loadHistory(0)]);
  },
  { immediate: true },
);

async function loadDetail(startPolling: boolean): Promise<OrderView | null> {
  const request = ++detailRequest;
  detailLoading.value = true;
  detailError.value = null;
  try {
    const result = await getOrder(orderNo.value);
    if (request === detailRequest) {
      order.value = result;
      if (startPolling) {
        polling.start(result);
      }
      return result;
    }
  } catch (error) {
    if (request === detailRequest) {
      detailError.value = error;
      polling.stop();
    }
  } finally {
    if (request === detailRequest) {
      detailLoading.value = false;
    }
  }
  return null;
}

async function loadHistory(targetPage: number): Promise<void> {
  const request = ++historyRequest;
  historyLoading.value = true;
  historyError.value = null;
  try {
    const result = await getOrderHistory(orderNo.value, {
      page: targetPage,
      size: 20,
    });
    if (request === historyRequest) {
      history.value = result;
    }
  } catch (error) {
    if (request === historyRequest) {
      historyError.value = error;
    }
  } finally {
    if (request === historyRequest) {
      historyLoading.value = false;
    }
  }
}

function manualRefresh(): void {
  pollError.value = null;
  pollingStopped.value = false;
  void loadDetail(true);
}

async function confirmCancel(reason: string): Promise<void> {
  if (!order.value) {
    return;
  }
  cancelPending.value = true;
  cancelError.value = null;
  cancelResolution.value = "";
  const submittedVersion = order.value.version;
  try {
    const result = await cancelOrder(order.value.orderNo, {
      version: submittedVersion,
      reason,
    });
    order.value = result;
    cancelDialogOpen.value = false;
    polling.stop();
    await loadHistory(0);
  } catch (error) {
    cancelError.value = error;
    cancelDialogOpen.value = false;
    if (requiresCancelRecheck(error)) {
      polling.stop();
      const refreshed = await loadDetail(false);
      if (refreshed) {
        if (refreshed.status === "CANCELLED") {
          cancelError.value = null;
          cancelResolution.value = "订单已经取消，无需再次提交。";
        } else if (isCancellableOrderStatus(refreshed.status)) {
          cancelResolution.value =
            "当前仍是可取消状态。如需重试，请重新打开取消对话框并再次确认。";
          polling.start(refreshed);
        } else {
          cancelResolution.value =
            "订单已进入其他状态，页面没有自动再次提交取消。";
        }
        await loadHistory(0);
      }
    }
  } finally {
    cancelPending.value = false;
  }
}

function requiresCancelRecheck(error: unknown): boolean {
  return (
    !isApplicationError(error) ||
    error.status === 0 ||
    error.status === 409 ||
    error.status >= 500
  );
}

function safePage(value: string): number {
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) && parsed >= 0 ? parsed : 0;
}

function historyReason(item: OrderStatusHistoryItem): string {
  if (item.reasonMessage) {
    return item.reasonMessage;
  }
  return {
    ORDER_CREATED: "用户创建订单",
    USER_CANCELLED: "用户取消订单",
    ORDER_EXPIRED: "订单超过有效期",
    PROVIDER_ALLOCATION_STARTED: "开始分配号码",
    PROVIDER_NUMBER_ALLOCATED: "号码分配成功",
    PROVIDER_WAITING_MESSAGE: "等待短信到达",
    MESSAGE_RECEIVED: "短信已到达",
    ORDER_COMPLETED: "订单已完成",
    PROVIDER_FAILED: "供应商处理失败",
    ORDER_REFUNDED: "订单已退款",
  }[item.reasonCode] ?? "订单状态已更新";
}

function statusLabel(status: OrderStatus): string {
  return {
    CREATED: "已创建",
    ALLOCATING: "分配号码中",
    NUMBER_ALLOCATED: "已分配号码",
    WAITING_MESSAGE: "等待短信",
    MESSAGE_RECEIVED: "已收到短信",
    COMPLETED: "已完成",
    CANCELLED: "已取消",
    EXPIRED: "已过期",
    FAILED: "失败",
    REFUNDED: "已退款",
  }[status];
}

function statusGuidance(status: OrderStatus): string {
  return {
    CREATED: "订单已创建并冻结相应资金，正在等待后台流程处理。",
    ALLOCATING: "系统正在分配号码，请保持页面打开或稍后回来查看。",
    NUMBER_ALLOCATED: "号码已分配，系统正在进入短信等待阶段。",
    WAITING_MESSAGE: "正在等待短信到达；当前网站只提供状态查看。",
    MESSAGE_RECEIVED: "短信已经到达，系统正在完成订单与资金处理。",
    COMPLETED: "订单已经完成，自动刷新已停止。",
    CANCELLED: "订单已经取消，相关冻结资金由后端状态机处理。",
    EXPIRED: "订单已超过有效期，自动刷新已停止。",
    FAILED: "订单处理失败；如资金状态有疑问，请结合钱包流水核对。",
    REFUNDED: "订单已经退款，请在后续钱包中心查看对应流水。",
  }[status];
}

function operatorLabel(operator: string): string {
  return { USER: "用户", SYSTEM: "系统", ADMIN: "管理员" }[operator] ?? "系统";
}
</script>
