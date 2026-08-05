import { parse } from "lossless-json";

import { readCsrfToken } from "./csrf-vault";
import {
  ApplicationError,
  applicationErrorFromResponse,
} from "./errors";
import { notifySessionExpired } from "./session-events";
import type { ApiResponse } from "./types";

const CSRF_EXEMPT_MUTATIONS = new Set([
  "/api/auth/login",
  "/api/auth/register",
]);
const SAFE_METHODS = new Set(["GET", "HEAD", "OPTIONS"]);

interface ApiRequestInit extends Omit<RequestInit, "body"> {
  body?: BodyInit | null;
  json?: unknown;
  csrf?: boolean;
}

function requestId(): string {
  return crypto.randomUUID();
}

function parseEnvelope(text: string): ApiResponse<unknown> | null {
  if (!text.trim()) {
    return null;
  }

  try {
    const payload = parse(text, null, {
      parseNumber: (value) => value,
    });
    if (
      typeof payload !== "object" ||
      payload === null ||
      !("success" in payload) ||
      !("code" in payload)
    ) {
      return null;
    }
    return payload as ApiResponse<unknown>;
  } catch {
    return null;
  }
}

function assertRelativeWebsitePath(url: string): void {
  if (!url.startsWith("/") || url.startsWith("//")) {
    throw new ApplicationError({
      status: 0,
      code: "CLIENT_ABSOLUTE_URL_FORBIDDEN",
      message: "网站请求必须使用同源相对路径。",
    });
  }

  let parsed: URL;
  try {
    parsed = new URL(url, window.location.origin);
  } catch {
    throw new ApplicationError({
      status: 0,
      code: "CLIENT_ABSOLUTE_URL_FORBIDDEN",
      message: "网站请求必须使用同源相对路径。",
    });
  }
  if (parsed.origin !== window.location.origin) {
    throw new ApplicationError({
      status: 0,
      code: "CLIENT_ABSOLUTE_URL_FORBIDDEN",
      message: "网站请求必须使用同源相对路径。",
    });
  }
  if (parsed.pathname.startsWith("/open-api/")) {
    throw new ApplicationError({
      status: 0,
      code: "CLIENT_OPENAPI_FORBIDDEN",
      message: "浏览器网站不能调用客户 OpenAPI。",
    });
  }
}

export async function apiRequest<T>(
  url: string,
  init: ApiRequestInit = {},
): Promise<T> {
  assertRelativeWebsitePath(url);

  const method = (init.method ?? "GET").toUpperCase();
  const unsafe = !SAFE_METHODS.has(method);
  const csrfRequired = init.csrf ?? unsafe;
  if (unsafe && init.csrf === false && !CSRF_EXEMPT_MUTATIONS.has(url)) {
    throw new ApplicationError({
      status: 0,
      code: "CLIENT_CSRF_BYPASS_FORBIDDEN",
      message: "该操作不能绕过 CSRF 保护。",
    });
  }

  const headers = new Headers(init.headers);
  headers.set("Accept", "application/json");
  headers.set("X-Request-Id", requestId());

  let body = init.body;
  if (init.json !== undefined) {
    headers.set("Content-Type", "application/json");
    body = JSON.stringify(init.json);
  }

  if (csrfRequired) {
    const csrf = readCsrfToken();
    if (!csrf) {
      throw new ApplicationError({
        status: 0,
        code: "CLIENT_CSRF_REQUIRED",
        message: "安全令牌尚未就绪，请刷新页面后重试。",
      });
    }
    headers.set(csrf.headerName, csrf.token);
  }

  let response: Response;
  try {
    response = await fetch(url, {
      ...init,
      method,
      headers,
      body,
      credentials: "include",
    });
  } catch {
    throw new ApplicationError({
      status: 0,
      code: "NETWORK_UNAVAILABLE",
      message: "无法连接服务，请检查网络后重试。",
    });
  }

  const payload = parseEnvelope(await response.text());
  if (!response.ok || payload?.success === false) {
    const error = applicationErrorFromResponse(response, payload);
    if (error.status === 401) {
      notifySessionExpired();
    }
    throw error;
  }
  if (!payload || payload.success !== true) {
    throw new ApplicationError({
      status: response.status,
      code: "CLIENT_INVALID_RESPONSE",
      message: "服务返回了无法识别的响应。",
      requestId: response.headers.get("X-Request-Id"),
    });
  }
  return payload.data as T;
}
