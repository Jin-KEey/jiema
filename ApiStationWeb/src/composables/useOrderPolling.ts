import { onScopeDispose, readonly, ref, type Ref } from "vue";

import {
  isTerminalOrderStatus,
  ORDER_STATUSES,
  type OrderView,
} from "@/api/order";

const KNOWN_STATUSES = new Set<string>(ORDER_STATUSES);

export interface OrderPollerOptions {
  fetchOrder: () => Promise<OrderView>;
  onOrder: (order: OrderView) => void;
  onError: (error: unknown, finalAttempt: boolean) => void;
  onActiveChange?: (active: boolean) => void;
  baseDelayMs?: number;
  maxDelayMs?: number;
  hiddenDelayMs?: number;
  maxConsecutiveErrors?: number;
  isPageHidden?: () => boolean;
  subscribeVisibility?: (listener: () => void) => () => void;
}

export interface OrderPoller {
  start(initialOrder: OrderView): void;
  stop(): void;
  refreshSoon(): void;
  isActive(): boolean;
}

export interface UseOrderPollingResult {
  active: Readonly<Ref<boolean>>;
  start(initialOrder: OrderView): void;
  stop(): void;
  refreshSoon(): void;
}

export function createOrderPoller(options: OrderPollerOptions): OrderPoller {
  const baseDelay = positiveDelay(options.baseDelayMs, 2_000);
  const maxDelay = positiveDelay(options.maxDelayMs, 15_000);
  const hiddenDelay = positiveDelay(options.hiddenDelayMs, 30_000);
  const maxErrors = Math.max(1, options.maxConsecutiveErrors ?? 5);
  const isPageHidden = options.isPageHidden ?? defaultPageHidden;
  const subscribeVisibility =
    options.subscribeVisibility ?? defaultVisibilitySubscription;

  let active = false;
  let timer: ReturnType<typeof setTimeout> | null = null;
  let inFlight = false;
  let generation = 0;
  let unchangedCount = 0;
  let consecutiveErrors = 0;
  let lastSignature = "";
  let unsubscribeVisibility: (() => void) | null = null;

  function setActive(value: boolean): void {
    if (active !== value) {
      active = value;
      options.onActiveChange?.(value);
    }
  }

  function clearTimer(): void {
    if (timer !== null) {
      clearTimeout(timer);
      timer = null;
    }
  }

  function stop(): void {
    generation += 1;
    clearTimer();
    unsubscribeVisibility?.();
    unsubscribeVisibility = null;
    setActive(false);
  }

  function schedule(delay: number): void {
    if (!active) {
      return;
    }
    clearTimer();
    const effectiveDelay = isPageHidden()
      ? Math.max(delay, hiddenDelay)
      : delay;
    timer = setTimeout(run, effectiveDelay);
  }

  function nextUnchangedDelay(): number {
    const exponent = Math.min(Math.floor(unchangedCount / 2), 4);
    return Math.min(maxDelay, baseDelay * 2 ** exponent);
  }

  function nextErrorDelay(): number {
    const exponent = Math.min(consecutiveErrors - 1, 4);
    return Math.min(maxDelay, baseDelay * 2 ** exponent);
  }

  async function run(): Promise<void> {
    timer = null;
    if (!active) {
      return;
    }
    if (inFlight) {
      schedule(baseDelay);
      return;
    }

    const currentGeneration = generation;
    inFlight = true;
    try {
      const order = await options.fetchOrder();
      if (!active || currentGeneration !== generation) {
        return;
      }

      consecutiveErrors = 0;
      const signature = orderSignature(order);
      unchangedCount = signature === lastSignature ? unchangedCount + 1 : 0;
      lastSignature = signature;
      options.onOrder(order);

      if (!isKnownStatus(order.status) || isTerminalOrderStatus(order.status)) {
        stop();
        return;
      }
      schedule(nextUnchangedDelay());
    } catch (error) {
      if (!active || currentGeneration !== generation) {
        return;
      }
      consecutiveErrors += 1;
      const finalAttempt = consecutiveErrors >= maxErrors;
      options.onError(error, finalAttempt);
      if (finalAttempt) {
        stop();
        return;
      }
      schedule(nextErrorDelay());
    } finally {
      inFlight = false;
    }
  }

  function start(initialOrder: OrderView): void {
    stop();
    if (
      !isKnownStatus(initialOrder.status) ||
      isTerminalOrderStatus(initialOrder.status)
    ) {
      return;
    }

    generation += 1;
    unchangedCount = 0;
    consecutiveErrors = 0;
    lastSignature = orderSignature(initialOrder);
    setActive(true);
    unsubscribeVisibility = subscribeVisibility(() => {
      if (active) {
        schedule(isPageHidden() ? hiddenDelay : baseDelay);
      }
    });
    schedule(baseDelay);
  }

  function refreshSoon(): void {
    if (active && !inFlight) {
      schedule(baseDelay);
    }
  }

  return { start, stop, refreshSoon, isActive: () => active };
}

export function useOrderPolling(
  options: OrderPollerOptions,
): UseOrderPollingResult {
  const active = ref(false);
  const poller = createOrderPoller({
    ...options,
    onActiveChange: (value) => {
      active.value = value;
      options.onActiveChange?.(value);
    },
  });
  onScopeDispose(poller.stop);
  return {
    active: readonly(active),
    start: poller.start,
    stop: poller.stop,
    refreshSoon: poller.refreshSoon,
  };
}

function isKnownStatus(status: string): boolean {
  return KNOWN_STATUSES.has(status);
}

function orderSignature(order: OrderView): string {
  return `${order.status}:${order.version}:${order.updatedAt}`;
}

function positiveDelay(value: number | undefined, fallback: number): number {
  return value !== undefined && Number.isFinite(value) && value > 0
    ? value
    : fallback;
}

function defaultPageHidden(): boolean {
  return typeof document !== "undefined" && document.visibilityState === "hidden";
}

function defaultVisibilitySubscription(listener: () => void): () => void {
  if (typeof document === "undefined") {
    return () => undefined;
  }
  document.addEventListener("visibilitychange", listener);
  return () => document.removeEventListener("visibilitychange", listener);
}
