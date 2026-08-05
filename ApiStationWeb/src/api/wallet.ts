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

export const WALLET_ACCOUNT_STATUSES = ["ACTIVE", "FROZEN"] as const;
export type WalletAccountStatus = (typeof WALLET_ACCOUNT_STATUSES)[number];

export const WALLET_RECHARGE_STATUSES = [
  "PENDING",
  "PAID",
  "CLOSED",
  "FAILED",
] as const;
export type WalletRechargeStatus = (typeof WALLET_RECHARGE_STATUSES)[number];

export const WALLET_TRANSACTION_TYPES = [
  "RECHARGE",
  "FREEZE",
  "DEBIT",
  "UNFREEZE",
  "REFUND",
  "ADJUST",
] as const;
export type WalletTransactionType = (typeof WALLET_TRANSACTION_TYPES)[number];

export const WALLET_TRANSACTION_DIRECTIONS = [
  "IN",
  "OUT",
  "FREEZE",
  "UNFREEZE",
] as const;
export type WalletTransactionDirection =
  (typeof WALLET_TRANSACTION_DIRECTIONS)[number];

export interface WalletAccountItem {
  id: Identifier;
  userId: Identifier;
  currency: string;
  availableBalance: DecimalAmount;
  frozenBalance: DecimalAmount;
  status: WalletAccountStatus;
  version: Version;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export interface WalletOpenRequest {
  currency: string;
}

export interface WalletRechargeItem {
  id: Identifier;
  rechargeNo: string;
  userId: Identifier;
  accountId: Identifier;
  amount: DecimalAmount;
  currency: string;
  channel: "TEST";
  externalTradeNo: string | null;
  idempotencyKey: string;
  status: WalletRechargeStatus;
  paidAt: LocalDateTime | null;
  expiresAt: LocalDateTime | null;
  remark: string | null;
  version: Version;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export interface WalletRechargeCreateRequest {
  currency: string;
  amount: DecimalAmount;
  idempotencyKey: string;
}

export interface WalletRechargeQuery extends PageQuery {
  accountId?: Identifier;
  currency?: string;
  channel?: "TEST";
  status?: WalletRechargeStatus;
}

export interface WalletTransactionItem {
  id: Identifier;
  transactionNo: string;
  accountId: Identifier;
  userId: Identifier;
  type: WalletTransactionType;
  bizNo: string;
  direction: WalletTransactionDirection;
  amount: DecimalAmount;
  currency: string;
  availableBefore: DecimalAmount;
  availableAfter: DecimalAmount;
  frozenBefore: DecimalAmount;
  frozenAfter: DecimalAmount;
  idempotencyKey: string;
  referenceTransactionNo: string | null;
  remark: string | null;
  createdAt: LocalDateTime;
}

export interface WalletTransactionQuery extends PageQuery {
  accountId?: Identifier;
  currency?: string;
  type?: WalletTransactionType;
  direction?: WalletTransactionDirection;
  bizNo?: string;
}

export function openWallet(
  request: WalletOpenRequest,
): Promise<WalletAccountItem> {
  return apiRequest<WalletAccountItem>("/api/wallet/accounts", {
    method: "POST",
    json: request,
  });
}

export function listWallets(): Promise<WalletAccountItem[]> {
  return apiRequest<WalletAccountItem[]>("/api/wallet/accounts");
}

export function getWallet(currency: string): Promise<WalletAccountItem> {
  return apiRequest<WalletAccountItem>(
    `/api/wallet/accounts/${apiPathSegment(currency.toUpperCase())}`,
  );
}

export function createTestRecharge(
  request: WalletRechargeCreateRequest,
): Promise<WalletRechargeItem> {
  return apiRequest<WalletRechargeItem>("/api/wallet/recharges", {
    method: "POST",
    json: request,
  });
}

export function getRecharge(rechargeNo: string): Promise<WalletRechargeItem> {
  return apiRequest<WalletRechargeItem>(
    `/api/wallet/recharges/${apiPathSegment(rechargeNo)}`,
  );
}

export function searchRecharges(
  query: WalletRechargeQuery = {},
): Promise<PageResult<WalletRechargeItem>> {
  return apiRequest<PageResult<WalletRechargeItem>>(
    withQuery("/api/wallet/recharges", {
      accountId: query.accountId,
      currency: query.currency,
      channel: query.channel,
      status: query.status,
      ...normalizedPageQuery(query),
    }),
  );
}

export function getTransaction(
  transactionNo: string,
): Promise<WalletTransactionItem> {
  return apiRequest<WalletTransactionItem>(
    `/api/wallet/transactions/${apiPathSegment(transactionNo)}`,
  );
}

export function searchTransactions(
  query: WalletTransactionQuery = {},
): Promise<PageResult<WalletTransactionItem>> {
  return apiRequest<PageResult<WalletTransactionItem>>(
    withQuery("/api/wallet/transactions", {
      accountId: query.accountId,
      currency: query.currency,
      type: query.type,
      direction: query.direction,
      bizNo: query.bizNo,
      ...normalizedPageQuery(query),
    }),
  );
}
