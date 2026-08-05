import type { ApiResponse, PageResult } from "@/api/types";

export const SYNTHETIC_PRODUCT_PAGE: PageResult<{
  id: string;
  salePrice: string;
  updatedAt: null;
}> = {
  items: [
    {
      id: "9223372036854775807",
      salePrice: "123456789012345.6789",
      updatedAt: null,
    },
  ],
  page: "0",
  size: "20",
  totalElements: "1",
  totalPages: "1",
};

export const SYNTHETIC_ORDER_POLL_SEQUENCE = [
  "CREATED",
  "ALLOCATING",
  "NUMBER_ALLOCATED",
  "WAITING_MESSAGE",
  "MESSAGE_RECEIVED",
  "COMPLETED",
] as const;

export const SYNTHETIC_ONE_TIME_CLIENT = {
  client: {
    id: "9223372036854775806",
    clientId: "client_fixture_001",
    clientName: "合成契约客户端",
    rateLimitPerMinute: "60",
    status: "ACTIVE",
    lastUsedAt: null,
    expiresAt: null,
    secretRotatedAt: "2026-08-04T12:00:00",
    ipWhitelist: [],
    version: "0",
    createdAt: "2026-08-04T12:00:00",
    updatedAt: "2026-08-04T12:00:00",
  },
  clientSecret: "synthetic-one-time-value-for-tests",
} as const;

export function successResponse<T>(
  data: T,
  status = 200,
  headers: Record<string, string> = {},
): Response {
  const payload: ApiResponse<T> = {
    success: true,
    code: "COMMON_SUCCESS",
    message: "成功",
    data,
    errors: [],
    timestamp: "2026-08-04T12:00:00Z",
  };
  return jsonResponse(payload, status, headers);
}

export function failureResponse(
  status: number,
  code: string,
  errors: Array<{ field: string; message: string }> = [],
  headers: Record<string, string> = {},
): Response {
  const payload: ApiResponse<null> = {
    success: false,
    code,
    message: "合成错误响应",
    data: null,
    errors,
    timestamp: "2026-08-04T12:00:00Z",
  };
  return jsonResponse(payload, status, headers);
}

function jsonResponse(
  payload: unknown,
  status: number,
  headers: Record<string, string>,
): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: { "Content-Type": "application/json", ...headers },
  });
}
