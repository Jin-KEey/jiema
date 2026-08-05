import { apiRequest } from "./http";
import { apiPathSegment, normalizedPageQuery, withQuery } from "./query";
import type {
  Identifier,
  LocalDateTime,
  PageQuery,
  PageResult,
  Version,
} from "./types";

export interface ApiClientItem {
  id: Identifier;
  clientId: string;
  clientName: string;
  rateLimitPerMinute: string;
  status: "ACTIVE" | "DISABLED" | "EXPIRED";
  lastUsedAt: LocalDateTime | null;
  expiresAt: LocalDateTime | null;
  secretRotatedAt: LocalDateTime;
  ipWhitelist: string[];
  version: Version;
  createdAt: LocalDateTime;
  updatedAt: LocalDateTime;
}

export interface ApiClientSecretResult {
  client: ApiClientItem;
  clientSecret: string;
}

export interface ApiClientQuery extends PageQuery {
  keyword?: string;
  status?: ApiClientItem["status"];
}

export interface ApiClientCreateRequest {
  clientName: string;
  rateLimitPerMinute?: number;
  expiresAt?: LocalDateTime;
  currentPassword: string;
}

export interface ApiClientSecretResetRequest {
  version: Version;
  expiresAt?: LocalDateTime;
  reason: string;
  currentPassword: string;
}

export interface ApiClientDisableRequest {
  version: Version;
  reason: string;
  currentPassword: string;
}

export interface ApiClientIpWhitelistRequest
  extends ApiClientDisableRequest {
  ipWhitelist: string[];
}

export type ApiClientActionMode = "reset" | "disable" | "whitelist";

export interface ApiClientActionSubmission {
  version: Version;
  reason: string;
  currentPassword: string;
  expiresAt?: LocalDateTime;
  ipWhitelist?: string[];
}

export function createApiClient(
  request: ApiClientCreateRequest,
): Promise<ApiClientSecretResult> {
  return apiRequest<ApiClientSecretResult>("/api/api-clients", {
    method: "POST",
    json: request,
  });
}

export function searchApiClients(
  query: ApiClientQuery = {},
): Promise<PageResult<ApiClientItem>> {
  return apiRequest<PageResult<ApiClientItem>>(
    withQuery("/api/api-clients", {
      keyword: query.keyword,
      status: query.status,
      ...normalizedPageQuery(query),
    }),
  );
}

export function getApiClient(clientId: string): Promise<ApiClientItem> {
  return apiRequest<ApiClientItem>(
    `/api/api-clients/${apiPathSegment(clientId)}`,
  );
}

export function resetApiClientSecret(
  clientId: string,
  request: ApiClientSecretResetRequest,
): Promise<ApiClientSecretResult> {
  return apiRequest<ApiClientSecretResult>(
    `/api/api-clients/${apiPathSegment(clientId)}/secret/reset`,
    { method: "POST", json: request },
  );
}

export function disableApiClient(
  clientId: string,
  request: ApiClientDisableRequest,
): Promise<ApiClientItem> {
  return apiRequest<ApiClientItem>(
    `/api/api-clients/${apiPathSegment(clientId)}/disable`,
    { method: "POST", json: request },
  );
}

export function updateApiClientIpWhitelist(
  clientId: string,
  request: ApiClientIpWhitelistRequest,
): Promise<ApiClientItem> {
  return apiRequest<ApiClientItem>(
    `/api/api-clients/${apiPathSegment(clientId)}/ip-whitelist`,
    { method: "PUT", json: request },
  );
}
