import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { OrderStatus, OrderView } from "@/api/order";

import { createOrderPoller } from "./useOrderPolling";

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  vi.useRealTimers();
});

describe("order poller", () => {
  it("backs off unchanged states and stops immediately at a terminal state", async () => {
    const fetchOrder = vi
      .fn<() => Promise<OrderView>>()
      .mockResolvedValueOnce(order("WAITING_MESSAGE", "1"))
      .mockResolvedValueOnce(order("WAITING_MESSAGE", "1"))
      .mockResolvedValueOnce(order("COMPLETED", "2"));
    const onOrder = vi.fn();
    const poller = createOrderPoller({
      fetchOrder,
      onOrder,
      onError: vi.fn(),
      baseDelayMs: 100,
      maxDelayMs: 800,
      hiddenDelayMs: 1_000,
    });

    poller.start(order("WAITING_MESSAGE", "1"));
    await vi.advanceTimersByTimeAsync(100);
    await vi.advanceTimersByTimeAsync(100);
    await vi.advanceTimersByTimeAsync(199);
    expect(fetchOrder).toHaveBeenCalledTimes(2);
    await vi.advanceTimersByTimeAsync(1);

    expect(fetchOrder).toHaveBeenCalledTimes(3);
    expect(onOrder).toHaveBeenLastCalledWith(
      expect.objectContaining({ status: "COMPLETED" }),
    );
    expect(poller.isActive()).toBe(false);
    await vi.runAllTimersAsync();
    expect(fetchOrder).toHaveBeenCalledTimes(3);
  });

  it("uses a slower hidden-page interval and refreshes sooner when visible", async () => {
    let hidden = true;
    let visibilityListener: (() => void) | null = null;
    const fetchOrder = vi
      .fn<() => Promise<OrderView>>()
      .mockResolvedValue(order("WAITING_MESSAGE", "1"));
    const poller = createOrderPoller({
      fetchOrder,
      onOrder: vi.fn(),
      onError: vi.fn(),
      baseDelayMs: 100,
      hiddenDelayMs: 1_000,
      isPageHidden: () => hidden,
      subscribeVisibility: (listener) => {
        visibilityListener = listener;
        return () => {
          visibilityListener = null;
        };
      },
    });

    poller.start(order("WAITING_MESSAGE", "1"));
    await vi.advanceTimersByTimeAsync(999);
    expect(fetchOrder).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(1);
    expect(fetchOrder).toHaveBeenCalledOnce();

    hidden = false;
    const listener = visibilityListener as (() => void) | null;
    listener?.();
    await vi.advanceTimersByTimeAsync(100);
    expect(fetchOrder).toHaveBeenCalledTimes(2);
    poller.stop();
    expect(visibilityListener).toBeNull();
  });

  it("stops after bounded consecutive errors", async () => {
    const failure = new Error("synthetic polling failure");
    const fetchOrder = vi
      .fn<() => Promise<OrderView>>()
      .mockRejectedValue(failure);
    const onError = vi.fn();
    const poller = createOrderPoller({
      fetchOrder,
      onOrder: vi.fn(),
      onError,
      baseDelayMs: 100,
      maxDelayMs: 800,
      maxConsecutiveErrors: 3,
    });

    poller.start(order("ALLOCATING", "1"));
    await vi.advanceTimersByTimeAsync(100);
    await vi.advanceTimersByTimeAsync(100);
    await vi.advanceTimersByTimeAsync(200);

    expect(fetchOrder).toHaveBeenCalledTimes(3);
    expect(onError).toHaveBeenLastCalledWith(failure, true);
    expect(poller.isActive()).toBe(false);
  });

  it("never overlaps requests and ignores a late result after stop", async () => {
    let resolveRequest: ((value: OrderView) => void) | null = null;
    const fetchOrder = vi.fn<() => Promise<OrderView>>(
      () =>
        new Promise((resolve) => {
          resolveRequest = resolve;
        }),
    );
    const onOrder = vi.fn();
    const poller = createOrderPoller({
      fetchOrder,
      onOrder,
      onError: vi.fn(),
      baseDelayMs: 100,
    });

    poller.start(order("CREATED", "0"));
    await vi.advanceTimersByTimeAsync(100);
    poller.refreshSoon();
    await vi.advanceTimersByTimeAsync(1_000);
    expect(fetchOrder).toHaveBeenCalledOnce();

    poller.stop();
    const resolve = resolveRequest as ((value: OrderView) => void) | null;
    resolve?.(order("COMPLETED", "1"));
    await Promise.resolve();
    expect(onOrder).not.toHaveBeenCalled();
  });

  it("keeps a restarted poll scheduled while the previous generation is in flight", async () => {
    const resolvers: Array<(value: OrderView) => void> = [];
    const fetchOrder = vi.fn<() => Promise<OrderView>>(
      () =>
        new Promise((resolve) => {
          resolvers.push(resolve);
        }),
    );
    const onOrder = vi.fn();
    const poller = createOrderPoller({
      fetchOrder,
      onOrder,
      onError: vi.fn(),
      baseDelayMs: 100,
    });

    poller.start(order("CREATED", "0"));
    await vi.advanceTimersByTimeAsync(100);
    expect(fetchOrder).toHaveBeenCalledOnce();

    poller.start(order("ALLOCATING", "1"));
    await vi.advanceTimersByTimeAsync(100);
    expect(fetchOrder).toHaveBeenCalledOnce();

    resolvers[0]?.(order("COMPLETED", "1"));
    await Promise.resolve();
    await vi.advanceTimersByTimeAsync(100);
    expect(fetchOrder).toHaveBeenCalledTimes(2);

    resolvers[1]?.(order("WAITING_MESSAGE", "2"));
    await Promise.resolve();
    expect(onOrder).toHaveBeenCalledOnce();
    expect(onOrder).toHaveBeenCalledWith(
      expect.objectContaining({ status: "WAITING_MESSAGE", version: "2" }),
    );
    expect(poller.isActive()).toBe(true);
    poller.stop();
  });
});

function order(status: OrderStatus, version: string): OrderView {
  return {
    orderNo: "SO_SYNTHETIC_001",
    userId: "900000000000000001",
    productSkuId: "900000000000000002",
    countryCode: "CN",
    serviceCode: "FIXTURE",
    skuName: "合成测试商品",
    salePrice: "1.2300",
    currency: "CNY",
    status,
    allocatedAt: null,
    messageReceivedAt: null,
    completedAt: status === "COMPLETED" ? "2026-08-04T12:05:00" : null,
    cancelledAt: null,
    expiresAt: "2026-08-04T12:10:00",
    version,
    createdAt: "2026-08-04T12:00:00",
    updatedAt: `2026-08-04T12:0${version}:00`,
  };
}
