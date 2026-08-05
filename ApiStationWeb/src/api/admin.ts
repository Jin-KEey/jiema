import type { OrderStatus, OrderView } from "./order";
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
import type {
  WalletAccountItem,
  WalletRechargeItem,
  WalletTransactionItem,
} from "./wallet";

export type EntityStatus = "ACTIVE" | "INACTIVE";
export type SkuStatus = "DRAFT" | "ACTIVE" | "INACTIVE";

export interface AdminCountryItem {
  id: Identifier;
  countryCode: string;
  dialCode: string | null;
  nameCn: string;
  nameEn: string | null;
  iconUrl: string | null;
  sortNo: string;
  status: EntityStatus;
  version: Version;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export interface CountryWriteRequest {
  countryCode: string;
  dialCode?: string;
  nameCn: string;
  nameEn?: string;
  iconUrl?: string;
  sortNo: number;
}

export interface CountryCreateRequest extends CountryWriteRequest {
  status?: EntityStatus;
}

export interface CountryUpdateRequest extends CountryWriteRequest {
  version: Version;
  reason: string;
}

export interface AdminServiceItem {
  id: Identifier;
  serviceCode: string;
  serviceName: string;
  platformName: string | null;
  description: string | null;
  iconUrl: string | null;
  sortNo: string;
  status: EntityStatus;
  version: Version;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export interface ServiceWriteRequest {
  serviceCode: string;
  serviceName: string;
  platformName?: string;
  description?: string;
  iconUrl?: string;
  sortNo: number;
}

export interface ServiceCreateRequest extends ServiceWriteRequest {
  status?: EntityStatus;
}

export interface ServiceUpdateRequest extends ServiceWriteRequest {
  version: Version;
  reason: string;
}

export interface AdminSkuItem {
  id: Identifier;
  skuCode: string;
  countryId: Identifier;
  countryCode: string;
  countryName: string;
  serviceId: Identifier;
  serviceCode: string;
  serviceName: string;
  operatorCode: string;
  salePrice: DecimalAmount;
  currency: string;
  validitySeconds: string;
  dailyLimitPerUser: string | null;
  sortNo: string;
  status: SkuStatus;
  version: Version;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export type AdminCatalogResource = "countries" | "services" | "skus";
export type AdminCatalogItem =
  | AdminCountryItem
  | AdminServiceItem
  | AdminSkuItem;
export type AdminCatalogCreateRequest =
  | CountryCreateRequest
  | ServiceCreateRequest
  | SkuCreateRequest;
export type AdminCatalogUpdateRequest =
  | CountryUpdateRequest
  | ServiceUpdateRequest
  | SkuUpdateRequest;

export interface AdminCatalogFormSubmission {
  request: AdminCatalogCreateRequest | AdminCatalogUpdateRequest;
}

export interface SkuWriteRequest {
  skuCode: string;
  countryId: Identifier;
  serviceId: Identifier;
  operatorCode?: string;
  salePrice: DecimalAmount;
  currency?: string;
  validitySeconds?: number;
  dailyLimitPerUser?: number;
  sortNo: number;
}

export interface SkuCreateRequest extends SkuWriteRequest {
  status?: SkuStatus;
}

export interface SkuUpdateRequest extends SkuWriteRequest {
  operatorCode: string;
  currency: string;
  validitySeconds: number;
  version: Version;
  reason: string;
}

export interface AdminListQuery extends PageQuery {
  keyword?: string;
  status?: string;
}

export interface AdminSkuQuery extends AdminListQuery {
  countryId?: Identifier;
  serviceId?: Identifier;
}

export interface VersionedReasonRequest {
  version: Version;
  reason: string;
}

export interface StatusChangeRequest<TStatus extends string>
  extends VersionedReasonRequest {
  status: TStatus;
}

export interface AdminOrderQuery extends PageQuery {
  userId?: Identifier;
  skuId?: Identifier;
  status?: OrderStatus;
  orderNo?: string;
  keyword?: string;
  createdFrom?: LocalDateTime;
  createdTo?: LocalDateTime;
}

export interface AdminOrderHistoryItem {
  fromStatus: OrderStatus | null;
  toStatus: OrderStatus;
  reasonCode: string;
  reasonMessage: string | null;
  operatorType: string;
  operatorId: Identifier | null;
  traceId: string | null;
  createdAt: LocalDateTime;
}

export interface AdminOrderHistoryPage
  extends PageResult<AdminOrderHistoryItem> {
  orderNo: string;
}

export interface AdminWalletQuery extends PageQuery {
  userId?: Identifier;
  currency?: string;
  status?: string;
}

export interface AdminRechargeQuery extends PageQuery {
  userId?: Identifier;
  accountId?: Identifier;
  currency?: string;
  channel?: string;
  status?: string;
}

export interface AdminTransactionQuery extends PageQuery {
  userId?: Identifier;
  accountId?: Identifier;
  currency?: string;
  type?: string;
  direction?: string;
  bizNo?: string;
}

export type RiskRuleScope = "GLOBAL" | "USER" | "IP" | "API_CLIENT";
export type RiskRuleStatus = "ACTIVE" | "DISABLED";
export type RiskLevel = "LOW" | "MEDIUM" | "HIGH" | "CRITICAL";
export type AdminRiskRuleKind = "rate-limits" | "blacklists";

export interface RiskRuleQuery extends PageQuery {
  keyword?: string;
  scope?: RiskRuleScope;
  status?: RiskRuleStatus;
}

export interface RiskRateLimitRuleItem {
  id: Identifier;
  ruleCode: string;
  ruleName: string;
  scope: RiskRuleScope;
  priority: string;
  httpMethod: string;
  pathPattern: string;
  limit: string;
  windowSeconds: string;
  riskLevel: RiskLevel;
  status: RiskRuleStatus;
  version: Version;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export interface RiskRateLimitRuleCreateRequest {
  ruleCode: string;
  ruleName: string;
  scope: RiskRuleScope;
  priority: number;
  httpMethod: string;
  pathPattern: string;
  limit: number;
  windowSeconds: number;
  riskLevel?: RiskLevel;
  status?: RiskRuleStatus;
}

export interface RiskRateLimitRuleUpdateRequest
  extends Omit<RiskRateLimitRuleCreateRequest, "ruleCode" | "status"> {
  version: Version;
  reason: string;
}

export interface RiskBlacklistRuleItem {
  id: Identifier;
  ruleCode: string;
  ruleName: string;
  scope: RiskRuleScope;
  priority: string;
  subjectHash: string;
  httpMethod: string;
  pathPattern: string;
  riskLevel: RiskLevel;
  status: RiskRuleStatus;
  version: Version;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export interface RiskBlacklistRuleCreateRequest {
  ruleCode: string;
  ruleName: string;
  scope: RiskRuleScope;
  priority: number;
  subjectValue?: string;
  httpMethod: string;
  pathPattern: string;
  riskLevel?: RiskLevel;
  status?: RiskRuleStatus;
}

export interface RiskBlacklistRuleUpdateRequest
  extends Omit<RiskBlacklistRuleCreateRequest, "ruleCode" | "status"> {
  version: Version;
  reason: string;
}

export type AdminRiskRuleItem =
  | RiskRateLimitRuleItem
  | RiskBlacklistRuleItem;

export interface AdminRiskRuleFormSubmission {
  request:
    | RiskRateLimitRuleCreateRequest
    | RiskRateLimitRuleUpdateRequest
    | RiskBlacklistRuleCreateRequest
    | RiskBlacklistRuleUpdateRequest;
}

export interface RiskEventQuery extends PageQuery {
  ruleId?: Identifier;
  userId?: Identifier;
  clientIp?: string;
  status?: "OPEN" | "HANDLED" | "IGNORED";
}

export interface RiskEventItem {
  eventNo: string;
  ruleId: Identifier | null;
  userId: Identifier | null;
  apiClientId: Identifier | null;
  eventType: string;
  riskLevel: RiskLevel;
  action: string;
  subjectType: string;
  subjectHash: string;
  clientIp: string | null;
  status: "OPEN" | "HANDLED" | "IGNORED";
  detailJson: string;
  handledBy: Identifier | null;
  handledAt: LocalDateTime | null;
  handleRemark: string | null;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export interface OperationAuditQuery extends PageQuery {
  operatorId?: Identifier;
  operation?: string;
  result?: string;
  targetType?: string;
  targetId?: string;
  from?: LocalDateTime;
  to?: LocalDateTime;
}

export interface OperationAuditItem {
  id: Identifier;
  operatorId: Identifier;
  operatorType: string;
  module: string;
  operation: string;
  targetType: string;
  targetId: string;
  result: string;
  detail: Readonly<Record<string, unknown>>;
  clientIp: string | null;
  traceId: string | null;
  createdAt: LocalDateTime;
}

export interface ProviderReconciliationItem {
  correlationHash: string;
  source: string;
  status: string;
  cost: DecimalAmount | null;
  currency: string | null;
  hasSmsCode: boolean;
  observedAt: LocalDateTime | null;
}

export interface ProviderReconciliationReport {
  localPending: ProviderReconciliationItem[];
  upstreamHistory: ProviderReconciliationItem[];
}

function adminSearch<T>(
  path: string,
  query: AdminListQuery = {},
): Promise<PageResult<T>> {
  return apiRequest<PageResult<T>>(
    withQuery(path, {
      keyword: query.keyword,
      status: query.status,
      ...normalizedPageQuery(query),
    }),
  );
}

function entityPath(base: string, id: Identifier): string {
  return `${base}/${apiPathSegment(id)}`;
}

export const adminCountryApi = {
  search: (query: AdminListQuery = {}) =>
    adminSearch<AdminCountryItem>("/admin-api/countries", query),
  get: (id: Identifier) =>
    apiRequest<AdminCountryItem>(entityPath("/admin-api/countries", id)),
  create: (request: CountryCreateRequest) =>
    apiRequest<AdminCountryItem>("/admin-api/countries", {
      method: "POST",
      json: request,
    }),
  update: (id: Identifier, request: CountryUpdateRequest) =>
    apiRequest<AdminCountryItem>(entityPath("/admin-api/countries", id), {
      method: "PUT",
      json: request,
    }),
  changeStatus: (
    id: Identifier,
    request: StatusChangeRequest<EntityStatus>,
  ) =>
    apiRequest<AdminCountryItem>(
      `${entityPath("/admin-api/countries", id)}/status`,
      { method: "PATCH", json: request },
    ),
  delete: (id: Identifier, request: VersionedReasonRequest) =>
    apiRequest<null>(
      withQuery(entityPath("/admin-api/countries", id), {
        version: request.version,
        reason: request.reason,
      }),
      { method: "DELETE" },
    ),
};

export const adminServiceApi = {
  search: (query: AdminListQuery = {}) =>
    adminSearch<AdminServiceItem>("/admin-api/services", query),
  get: (id: Identifier) =>
    apiRequest<AdminServiceItem>(entityPath("/admin-api/services", id)),
  create: (request: ServiceCreateRequest) =>
    apiRequest<AdminServiceItem>("/admin-api/services", {
      method: "POST",
      json: request,
    }),
  update: (id: Identifier, request: ServiceUpdateRequest) =>
    apiRequest<AdminServiceItem>(entityPath("/admin-api/services", id), {
      method: "PUT",
      json: request,
    }),
  changeStatus: (
    id: Identifier,
    request: StatusChangeRequest<EntityStatus>,
  ) =>
    apiRequest<AdminServiceItem>(
      `${entityPath("/admin-api/services", id)}/status`,
      { method: "PATCH", json: request },
    ),
  delete: (id: Identifier, request: VersionedReasonRequest) =>
    apiRequest<null>(
      withQuery(entityPath("/admin-api/services", id), {
        version: request.version,
        reason: request.reason,
      }),
      { method: "DELETE" },
    ),
};

export const adminSkuApi = {
  search: (query: AdminSkuQuery = {}) =>
    apiRequest<PageResult<AdminSkuItem>>(
      withQuery("/admin-api/skus", {
        keyword: query.keyword,
        countryId: query.countryId,
        serviceId: query.serviceId,
        status: query.status,
        ...normalizedPageQuery(query),
      }),
    ),
  get: (id: Identifier) =>
    apiRequest<AdminSkuItem>(entityPath("/admin-api/skus", id)),
  create: (request: SkuCreateRequest) =>
    apiRequest<AdminSkuItem>("/admin-api/skus", {
      method: "POST",
      json: request,
    }),
  update: (id: Identifier, request: SkuUpdateRequest) =>
    apiRequest<AdminSkuItem>(entityPath("/admin-api/skus", id), {
      method: "PUT",
      json: request,
    }),
  changeStatus: (id: Identifier, request: StatusChangeRequest<SkuStatus>) =>
    apiRequest<AdminSkuItem>(
      `${entityPath("/admin-api/skus", id)}/status`,
      { method: "PATCH", json: request },
    ),
  delete: (id: Identifier, request: VersionedReasonRequest) =>
    apiRequest<null>(
      withQuery(entityPath("/admin-api/skus", id), {
        version: request.version,
        reason: request.reason,
      }),
      { method: "DELETE" },
    ),
};

export function searchAdminOrders(
  query: AdminOrderQuery = {},
): Promise<PageResult<OrderView>> {
  return apiRequest<PageResult<OrderView>>(
    withQuery("/admin-api/orders", {
      userId: query.userId,
      skuId: query.skuId,
      status: query.status,
      orderNo: query.orderNo,
      keyword: query.keyword,
      createdFrom: query.createdFrom,
      createdTo: query.createdTo,
      ...normalizedPageQuery(query),
    }),
  );
}

export function getAdminOrder(orderNo: string): Promise<OrderView> {
  return apiRequest<OrderView>(
    `/admin-api/orders/${apiPathSegment(orderNo)}`,
  );
}

export function getAdminOrderHistory(
  orderNo: string,
  query: PageQuery = {},
): Promise<AdminOrderHistoryPage> {
  return apiRequest<AdminOrderHistoryPage>(
    withQuery(`/admin-api/orders/${apiPathSegment(orderNo)}/history`, {
      ...normalizedPageQuery(query),
    }),
  );
}

export function searchAdminWallets(
  query: AdminWalletQuery = {},
): Promise<PageResult<WalletAccountItem>> {
  return apiRequest<PageResult<WalletAccountItem>>(
    withQuery("/admin-api/wallet/accounts", {
      userId: query.userId,
      currency: query.currency,
      status: query.status,
      ...normalizedPageQuery(query),
    }),
  );
}

export function getAdminWallet(id: Identifier): Promise<WalletAccountItem> {
  return apiRequest<WalletAccountItem>(
    entityPath("/admin-api/wallet/accounts", id),
  );
}

export function changeAdminWalletStatus(
  id: Identifier,
  request: StatusChangeRequest<WalletAccountItem["status"]>,
): Promise<WalletAccountItem> {
  return apiRequest<WalletAccountItem>(
    `${entityPath("/admin-api/wallet/accounts", id)}/status`,
    { method: "PATCH", json: request },
  );
}

export function searchAdminRecharges(
  query: AdminRechargeQuery = {},
): Promise<PageResult<WalletRechargeItem>> {
  return apiRequest<PageResult<WalletRechargeItem>>(
    withQuery("/admin-api/wallet/recharges", {
      userId: query.userId,
      accountId: query.accountId,
      currency: query.currency,
      channel: query.channel,
      status: query.status,
      ...normalizedPageQuery(query),
    }),
  );
}

export function getAdminRecharge(
  rechargeNo: string,
): Promise<WalletRechargeItem> {
  return apiRequest<WalletRechargeItem>(
    `/admin-api/wallet/recharges/${apiPathSegment(rechargeNo)}`,
  );
}

export function searchAdminTransactions(
  query: AdminTransactionQuery = {},
): Promise<PageResult<WalletTransactionItem>> {
  return apiRequest<PageResult<WalletTransactionItem>>(
    withQuery("/admin-api/wallet/transactions", {
      userId: query.userId,
      accountId: query.accountId,
      currency: query.currency,
      type: query.type,
      direction: query.direction,
      bizNo: query.bizNo,
      ...normalizedPageQuery(query),
    }),
  );
}

export function getAdminTransaction(
  transactionNo: string,
): Promise<WalletTransactionItem> {
  return apiRequest<WalletTransactionItem>(
    `/admin-api/wallet/transactions/${apiPathSegment(transactionNo)}`,
  );
}

export const adminRiskRateLimitApi = {
  search: (query: RiskRuleQuery = {}) =>
    apiRequest<PageResult<RiskRateLimitRuleItem>>(
      withQuery("/admin-api/risk/rate-limit-rules", {
        keyword: query.keyword,
        scope: query.scope,
        status: query.status,
        ...normalizedPageQuery(query),
      }),
    ),
  get: (id: Identifier) =>
    apiRequest<RiskRateLimitRuleItem>(
      entityPath("/admin-api/risk/rate-limit-rules", id),
    ),
  create: (request: RiskRateLimitRuleCreateRequest) =>
    apiRequest<RiskRateLimitRuleItem>("/admin-api/risk/rate-limit-rules", {
      method: "POST",
      json: request,
    }),
  update: (id: Identifier, request: RiskRateLimitRuleUpdateRequest) =>
    apiRequest<RiskRateLimitRuleItem>(
      entityPath("/admin-api/risk/rate-limit-rules", id),
      { method: "PUT", json: request },
    ),
  changeStatus: (
    id: Identifier,
    request: StatusChangeRequest<RiskRuleStatus>,
  ) =>
    apiRequest<RiskRateLimitRuleItem>(
      `${entityPath("/admin-api/risk/rate-limit-rules", id)}/status`,
      { method: "PATCH", json: request },
    ),
};

export const adminRiskBlacklistApi = {
  search: (query: RiskRuleQuery = {}) =>
    apiRequest<PageResult<RiskBlacklistRuleItem>>(
      withQuery("/admin-api/risk/blacklist-rules", {
        keyword: query.keyword,
        scope: query.scope,
        status: query.status,
        ...normalizedPageQuery(query),
      }),
    ),
  get: (id: Identifier) =>
    apiRequest<RiskBlacklistRuleItem>(
      entityPath("/admin-api/risk/blacklist-rules", id),
    ),
  create: (request: RiskBlacklistRuleCreateRequest) =>
    apiRequest<RiskBlacklistRuleItem>("/admin-api/risk/blacklist-rules", {
      method: "POST",
      json: request,
    }),
  update: (id: Identifier, request: RiskBlacklistRuleUpdateRequest) =>
    apiRequest<RiskBlacklistRuleItem>(
      entityPath("/admin-api/risk/blacklist-rules", id),
      { method: "PUT", json: request },
    ),
  changeStatus: (
    id: Identifier,
    request: StatusChangeRequest<RiskRuleStatus>,
  ) =>
    apiRequest<RiskBlacklistRuleItem>(
      `${entityPath("/admin-api/risk/blacklist-rules", id)}/status`,
      { method: "PATCH", json: request },
    ),
};

export function searchRiskEvents(
  query: RiskEventQuery = {},
): Promise<PageResult<RiskEventItem>> {
  return apiRequest<PageResult<RiskEventItem>>(
    withQuery("/admin-api/risk/events", {
      ruleId: query.ruleId,
      userId: query.userId,
      clientIp: query.clientIp,
      status: query.status,
      ...normalizedPageQuery(query),
    }),
  );
}

export function changeRiskEventStatus(
  eventNo: string,
  request: { status: "HANDLED" | "IGNORED"; remark: string },
): Promise<RiskEventItem> {
  return apiRequest<RiskEventItem>(
    `/admin-api/risk/events/${apiPathSegment(eventNo)}/status`,
    { method: "PATCH", json: request },
  );
}

export function searchOperationAudits(
  query: OperationAuditQuery = {},
): Promise<PageResult<OperationAuditItem>> {
  return apiRequest<PageResult<OperationAuditItem>>(
    withQuery("/admin-api/audit/operations", {
      operatorId: query.operatorId,
      operation: query.operation,
      result: query.result,
      targetType: query.targetType,
      targetId: query.targetId,
      from: query.from,
      to: query.to,
      ...normalizedPageQuery(query),
    }),
  );
}

export function getLubanReconciliation(
  language: "en" | "zh" = "zh",
  page = 1,
  localLimit = 50,
): Promise<ProviderReconciliationReport> {
  return apiRequest<ProviderReconciliationReport>(
    withQuery("/admin-api/providers/luban/reconciliations", {
      language,
      page,
      localLimit,
    }),
  );
}
