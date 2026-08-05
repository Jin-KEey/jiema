import { apiRequest } from "./http";
import { apiPathSegment, normalizedPageQuery, withQuery } from "./query";
import type {
  DecimalAmount,
  Identifier,
  LocalDateTime,
  PageQuery,
  PageResult,
  Version,
} from "./types";

export const ORDER_STATUSES = [
  "CREATED",
  "ALLOCATING",
  "NUMBER_ALLOCATED",
  "WAITING_MESSAGE",
  "MESSAGE_RECEIVED",
  "COMPLETED",
  "CANCELLED",
  "EXPIRED",
  "FAILED",
  "REFUNDED",
] as const;

export type OrderStatus = (typeof ORDER_STATUSES)[number];

export interface OrderItem {
  id: Identifier;
  orderNo: string;
  userId: Identifier;
  productSkuId: Identifier;
  countryCode: string;
  serviceCode: string;
  skuName: string;
  salePrice: DecimalAmount;
  currency: string;
  status: OrderStatus;
  expiresAt: LocalDateTime;
  version: Version;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export interface OrderView {
  orderNo: string;
  userId: Identifier;
  productSkuId: Identifier;
  countryCode: string;
  serviceCode: string;
  skuName: string;
  salePrice: DecimalAmount;
  currency: string;
  status: OrderStatus;
  allocatedAt: LocalDateTime | null;
  messageReceivedAt: LocalDateTime | null;
  completedAt: LocalDateTime | null;
  cancelledAt: LocalDateTime | null;
  expiresAt: LocalDateTime;
  version: Version;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export interface OrderCreateRequest {
  skuId: Identifier;
  idempotencyKey: string;
}

export interface OrderCancelRequest {
  version: Version;
  reason: string;
}

export interface OrderQuery extends PageQuery {
  skuId?: Identifier;
  status?: OrderStatus;
  orderNo?: string;
  keyword?: string;
  createdFrom?: LocalDateTime;
  createdTo?: LocalDateTime;
}

export interface OrderStatusHistoryItem {
  fromStatus: OrderStatus | null;
  toStatus: OrderStatus;
  reasonCode: string;
  reasonMessage: string | null;
  operatorType: string;
  createdAt: LocalDateTime;
}

export interface OrderStatusHistoryPage
  extends PageResult<OrderStatusHistoryItem> {
  orderNo: string;
}

const TERMINAL_STATUSES = new Set<OrderStatus>([
  "COMPLETED",
  "CANCELLED",
  "EXPIRED",
  "FAILED",
  "REFUNDED",
]);

const CANCELLABLE_STATUSES = new Set<OrderStatus>([
  "CREATED",
  "ALLOCATING",
  "NUMBER_ALLOCATED",
  "WAITING_MESSAGE",
]);

export function isTerminalOrderStatus(status: OrderStatus): boolean {
  return TERMINAL_STATUSES.has(status);
}

export function isCancellableOrderStatus(status: OrderStatus): boolean {
  return CANCELLABLE_STATUSES.has(status);
}

export function createOrder(request: OrderCreateRequest): Promise<OrderItem> {
  return apiRequest<OrderItem>("/api/orders", {
    method: "POST",
    json: request,
  });
}

export function searchOrders(
  query: OrderQuery = {},
): Promise<PageResult<OrderView>> {
  const page = normalizedPageQuery(query);
  return apiRequest<PageResult<OrderView>>(
    withQuery("/api/orders", {
      skuId: query.skuId,
      status: query.status,
      orderNo: query.orderNo,
      keyword: query.keyword,
      createdFrom: query.createdFrom,
      createdTo: query.createdTo,
      ...page,
    }),
  );
}

export function getOrder(orderNo: string): Promise<OrderView> {
  return apiRequest<OrderView>(`/api/orders/${apiPathSegment(orderNo)}`);
}

export function getOrderHistory(
  orderNo: string,
  query: PageQuery = {},
): Promise<OrderStatusHistoryPage> {
  return apiRequest<OrderStatusHistoryPage>(
    withQuery(`/api/orders/${apiPathSegment(orderNo)}/history`, {
      ...normalizedPageQuery(query),
    }),
  );
}

export function cancelOrder(
  orderNo: string,
  request: OrderCancelRequest,
): Promise<OrderView> {
  return apiRequest<OrderView>(
    `/api/orders/${apiPathSegment(orderNo)}/cancel`,
    { method: "POST", json: request },
  );
}
